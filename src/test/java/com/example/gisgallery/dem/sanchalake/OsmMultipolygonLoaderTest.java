package com.example.gisgallery.dem.sanchalake;

import com.example.gisgallery.dem.sanchalake.infrastructure.osm.OsmMultipolygonLoader;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Geometry;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

class OsmMultipolygonLoaderTest {

    @Test
    void loads_simple_relation_polygon() throws Exception {
        String osm = """
                <?xml version="1.0" encoding="UTF-8"?>
                <osm version="0.6" generator="test">
                  <node id="1" lat="0.0" lon="0.0" />
                  <node id="2" lat="0.0" lon="1.0" />
                  <node id="3" lat="1.0" lon="1.0" />
                  <node id="4" lat="1.0" lon="0.0" />
                  <way id="10">
                    <nd ref="1" />
                    <nd ref="2" />
                    <nd ref="3" />
                    <nd ref="4" />
                    <nd ref="1" />
                  </way>
                  <relation id="99">
                    <member type="way" ref="10" role="outer" />
                    <tag k="type" v="multipolygon" />
                    <tag k="natural" v="water" />
                  </relation>
                </osm>
                """;

        Path tmp = Files.createTempFile("osm_", ".osm");
        try {
            Files.writeString(tmp, osm, StandardCharsets.UTF_8);
            Geometry g = new OsmMultipolygonLoader().loadRelationAsGeometry(tmp, 99L);
            Assertions.assertNotNull(g);
            Assertions.assertFalse(g.isEmpty());
            Assertions.assertTrue(g.getArea() > 0.9 && g.getArea() < 1.1);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}

