package com.example.gisgallery.dem.sanchalake.infrastructure.osm;

import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.LinearRing;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.geom.PrecisionModel;
import org.locationtech.jts.geom.util.GeometryFixer;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamReader;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * @author clpz299
 */
public class OsmMultipolygonLoader {

    private final GeometryFactory gf = new GeometryFactory(new PrecisionModel(), 4326);

    public Geometry loadRelationAsGeometry(Path osmPath, long relationId) {
        try {
            Map<Long, Coordinate> nodes = new HashMap<>();
            Map<Long, List<Long>> ways = new HashMap<>();

            RelationSpec target = new RelationSpec();

            XMLInputFactory f = XMLInputFactory.newFactory();
            f.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, Boolean.FALSE);
            f.setProperty(XMLInputFactory.SUPPORT_DTD, Boolean.FALSE);

            try (InputStream in = Files.newInputStream(osmPath)) {
                XMLStreamReader r = f.createXMLStreamReader(in);

                long currentNodeId = Long.MIN_VALUE;
                Double currentNodeLon = null;
                Double currentNodeLat = null;

                long currentWayId = Long.MIN_VALUE;
                List<Long> currentWayNds = null;

                boolean inRelation = false;
                long currentRelationId = Long.MIN_VALUE;

                while (r.hasNext()) {
                    int ev = r.next();
                    if (ev == XMLStreamConstants.START_ELEMENT) {
                        String name = r.getLocalName();
                        if ("node".equals(name)) {
                            currentNodeId = parseLongAttr(r, "id", Long.MIN_VALUE);
                            currentNodeLat = parseDoubleAttr(r, "lat");
                            currentNodeLon = parseDoubleAttr(r, "lon");
                            if (currentNodeId != Long.MIN_VALUE && currentNodeLat != null && currentNodeLon != null) {
                                nodes.put(currentNodeId, new Coordinate(currentNodeLon, currentNodeLat));
                            }
                        } else if ("way".equals(name)) {
                            currentWayId = parseLongAttr(r, "id", Long.MIN_VALUE);
                            currentWayNds = new ArrayList<>();
                        } else if ("nd".equals(name) && currentWayNds != null) {
                            long ref = parseLongAttr(r, "ref", Long.MIN_VALUE);
                            if (ref != Long.MIN_VALUE) {
                                currentWayNds.add(ref);
                            }
                        } else if ("relation".equals(name)) {
                            currentRelationId = parseLongAttr(r, "id", Long.MIN_VALUE);
                            inRelation = currentRelationId == relationId;
                        } else if ("member".equals(name) && inRelation) {
                            String type = attr(r, "type");
                            String role = attr(r, "role");
                            long ref = parseLongAttr(r, "ref", Long.MIN_VALUE);
                            if ("way".equals(type) && ref != Long.MIN_VALUE) {
                                if ("outer".equals(role)) target.outerWayIds.add(ref);
                                if ("inner".equals(role)) target.innerWayIds.add(ref);
                            }
                        }
                    } else if (ev == XMLStreamConstants.END_ELEMENT) {
                        String name = r.getLocalName();
                        if ("way".equals(name)) {
                            if (currentWayId != Long.MIN_VALUE && currentWayNds != null && !currentWayNds.isEmpty()) {
                                ways.put(currentWayId, currentWayNds);
                            }
                            currentWayId = Long.MIN_VALUE;
                            currentWayNds = null;
                        } else if ("relation".equals(name)) {
                            inRelation = false;
                            currentRelationId = Long.MIN_VALUE;
                        }
                    }
                }
            }

            List<LinearRing> outers = assembleRings(nodes, ways, target.outerWayIds);
            List<LinearRing> inners = assembleRings(nodes, ways, target.innerWayIds);

            if (outers.isEmpty()) {
                throw new IllegalStateException("OSM relation outer rings not found: " + relationId);
            }

            List<Polygon> polys = new ArrayList<>();
            for (LinearRing outer : outers) {
                List<LinearRing> holes = new ArrayList<>();
                for (LinearRing inner : inners) {
                    if (outer.getEnvelopeInternal().contains(inner.getEnvelopeInternal())) {
                        holes.add(inner);
                    }
                }
                Polygon p = gf.createPolygon(outer, holes.toArray(new LinearRing[0]));
                Geometry fixed = GeometryFixer.fix(p);
                if (!fixed.isEmpty() && fixed instanceof Polygon fp) {
                    polys.add(fp);
                } else if (!fixed.isEmpty()) {
                    for (int i = 0; i < fixed.getNumGeometries(); i++) {
                        Geometry g = fixed.getGeometryN(i);
                        if (g instanceof Polygon pg && !pg.isEmpty()) polys.add(pg);
                    }
                }
            }

            if (polys.size() == 1) {
                return polys.get(0);
            }
            return gf.createMultiPolygon(polys.toArray(new Polygon[0]));
        } catch (Exception e) {
            throw new IllegalStateException("Load OSM multipolygon failed: " + e.getMessage(), e);
        }
    }

    private List<LinearRing> assembleRings(Map<Long, Coordinate> nodes, Map<Long, List<Long>> ways, Set<Long> wayIds) {
        List<List<Long>> segments = new ArrayList<>();
        for (Long id : wayIds) {
            List<Long> nds = ways.get(id);
            if (nds == null || nds.size() < 2) continue;
            segments.add(new ArrayList<>(nds));
        }

        List<LinearRing> rings = new ArrayList<>();
        while (!segments.isEmpty()) {
            List<Long> ring = segments.remove(segments.size() - 1);
            boolean progressed = true;
            while (progressed) {
                progressed = false;
                long start = ring.get(0);
                long end = ring.get(ring.size() - 1);
                if (start == end) break;
                for (int i = 0; i < segments.size(); i++) {
                    List<Long> seg = segments.get(i);
                    long segStart = seg.get(0);
                    long segEnd = seg.get(seg.size() - 1);
                    if (end == segStart) {
                        ring.addAll(seg.subList(1, seg.size()));
                        segments.remove(i);
                        progressed = true;
                        break;
                    }
                    if (end == segEnd) {
                        reverseInPlace(seg);
                        ring.addAll(seg.subList(1, seg.size()));
                        segments.remove(i);
                        progressed = true;
                        break;
                    }
                    if (start == segEnd) {
                        ring.addAll(0, seg.subList(0, seg.size() - 1));
                        segments.remove(i);
                        progressed = true;
                        break;
                    }
                    if (start == segStart) {
                        reverseInPlace(seg);
                        ring.addAll(0, seg.subList(0, seg.size() - 1));
                        segments.remove(i);
                        progressed = true;
                        break;
                    }
                }
            }

            Coordinate[] coords = toCoordinates(nodes, ring);
            if (coords.length >= 4 && coords[0].equals2D(coords[coords.length - 1])) {
                rings.add(gf.createLinearRing(coords));
            }
        }
        return rings;
    }

    private Coordinate[] toCoordinates(Map<Long, Coordinate> nodes, List<Long> ringNodeIds) {
        List<Coordinate> coords = new ArrayList<>(ringNodeIds.size());
        for (Long nid : ringNodeIds) {
            Coordinate c = nodes.get(nid);
            if (c != null) coords.add(new Coordinate(c));
        }
        if (coords.size() >= 3 && !coords.get(0).equals2D(coords.get(coords.size() - 1))) {
            coords.add(new Coordinate(coords.get(0)));
        }
        return coords.toArray(new Coordinate[0]);
    }

    private static void reverseInPlace(List<Long> list) {
        for (int i = 0, j = list.size() - 1; i < j; i++, j--) {
            Long tmp = list.get(i);
            list.set(i, list.get(j));
            list.set(j, tmp);
        }
    }

    private static String attr(XMLStreamReader r, String name) {
        return r.getAttributeValue(null, name);
    }

    private static Long parseLongAttr(XMLStreamReader r, String name, long def) {
        String v = attr(r, name);
        if (v == null || v.isBlank()) return def;
        try {
            return Long.parseLong(v);
        } catch (Exception e) {
            return def;
        }
    }

    private static Double parseDoubleAttr(XMLStreamReader r, String name) {
        String v = attr(r, name);
        if (v == null || v.isBlank()) return null;
        try {
            return Double.parseDouble(v);
        } catch (Exception e) {
            return null;
        }
    }

    private static class RelationSpec {
        private final Set<Long> outerWayIds = new HashSet<>();
        private final Set<Long> innerWayIds = new HashSet<>();
    }
}

