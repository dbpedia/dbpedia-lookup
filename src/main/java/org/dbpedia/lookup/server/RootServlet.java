package org.dbpedia.lookup.server;

import java.io.IOException;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Everything outside the API when no home directory is served: {@code /} and {@code /api/}
 * redirect to {@code /api}, other paths answer 404 with a pointer to it. Every response carries
 * the {@code service-desc} link, so a client that starts at the host root finds the API.
 */
public class RootServlet extends HttpServlet {

    private static final long serialVersionUID = 1L;

    @Override
    protected void service(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        resp.setHeader("Link", ServiceDescriptionLinkFilter.LINK);
        String path = req.getRequestURI();
        if ("GET".equals(req.getMethod()) || "HEAD".equals(req.getMethod())) {
            if ("/".equals(path) || "/api/".equals(path)) {
                resp.setStatus(HttpServletResponse.SC_FOUND);
                resp.setHeader("Location", "/api");
                return;
            }
        }
        Http.error(resp, HttpServletResponse.SC_NOT_FOUND,
                "not found: " + path + "; the API and its description are at /api");
    }
}
