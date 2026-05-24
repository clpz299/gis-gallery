package com.example.gisgallery.common.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * @author clpz299
 */
@Component
public class RequestIdFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RequestIdFilter.class);

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String rid = request.getHeader("X-Request-Id");
        if (rid == null || rid.isBlank()) {
            rid = UUID.randomUUID().toString().replace("-", "");
        }
        MDC.put("rid", rid);
        StatusCaptureResponseWrapper resp = new StatusCaptureResponseWrapper(response);
        resp.setHeader("X-Request-Id", rid);
        Instant start = Instant.now();
        try {
            log.info("[http] start rid={} {} {}", rid, request.getMethod(), request.getRequestURI());
            filterChain.doFilter(request, resp);
        } finally {
            Duration took = Duration.between(start, Instant.now());
            log.info("[http] end rid={} status={} tookMs={} {} {}", rid, resp.getStatus(), took.toMillis(), request.getMethod(), request.getRequestURI());
            MDC.remove("rid");
        }
    }

    private static class StatusCaptureResponseWrapper extends HttpServletResponseWrapper {

        private int status = 200;

        public StatusCaptureResponseWrapper(HttpServletResponse response) {
            super(response);
        }

        @Override
        public void setStatus(int sc) {
            super.setStatus(sc);
            this.status = sc;
        }

        @Override
        public void sendError(int sc) throws IOException {
            super.sendError(sc);
            this.status = sc;
        }

        @Override
        public void sendError(int sc, String msg) throws IOException {
            super.sendError(sc, msg);
            this.status = sc;
        }

        @Override
        public void sendRedirect(String location) throws IOException {
            super.sendRedirect(location);
            this.status = 302;
        }

        @Override
        public void setHeader(String name, String value) {
            super.setHeader(name, value);
        }

        @Override
        public int getStatus() {
            return status;
        }
    }
}
