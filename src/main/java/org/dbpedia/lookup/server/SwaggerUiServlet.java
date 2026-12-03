package org.dbpedia.lookup.server;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Map;
import java.util.Properties;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Serves the Swagger UI assets from the webjar inside the Lookup jar under {@code /api/ui/}, so
 * the HTML view of {@code GET /api} works offline and loads nothing from third parties.
 */
public class SwaggerUiServlet extends HttpServlet {

    private static final long serialVersionUID = 1L;

    public static final String PATH = "/api/ui";

    private static final String WEBJAR = "META-INF/resources/webjars/swagger-ui/";

    private static final Map<String, String> TYPES = Map.of(
            "js", "application/javascript",
            "css", "text/css",
            "png", "image/png",
            "html", "text/html",
            "map", "application/json");

    private String base;

    @Override
    public void init() throws ServletException {
        base = WEBJAR + version() + "/";
    }

    static String version() throws ServletException {
        try (InputStream in = SwaggerUiServlet.class.getClassLoader()
                .getResourceAsStream("META-INF/maven/org.webjars/swagger-ui/pom.properties")) {
            if (in == null) {
                throw new ServletException("Swagger UI webjar not found on the classpath");
            }
            Properties properties = new Properties();
            properties.load(in);
            return properties.getProperty("version");
        } catch (IOException e) {
            throw new ServletException(e);
        }
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String name = Http.segment(req);
        if (name == null || name.contains("..") || name.contains("/") || name.contains("\\")) {
            resp.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        String extension = name.substring(name.lastIndexOf('.') + 1);
        String type = TYPES.get(extension);
        try (InputStream in = type == null ? null : getClass().getClassLoader().getResourceAsStream(base + name)) {
            if (in == null) {
                resp.sendError(HttpServletResponse.SC_NOT_FOUND);
                return;
            }
            resp.setContentType(type);
            resp.setHeader("Cache-Control", "public, max-age=86400");
            try (OutputStream out = resp.getOutputStream()) {
                in.transferTo(out);
            }
        }
    }

    /** The documentation page: Swagger UI pointed at GET /api as JSON. */
    static String page() {
        return """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                  <meta charset="utf-8">
                  <meta name="viewport" content="width=device-width, initial-scale=1">
                  <title>DBpedia Lookup API</title>
                  <link rel="stylesheet" href="/api/ui/swagger-ui.css">
                  <link rel="icon" type="image/png" href="/api/ui/favicon-32x32.png">
                  <link rel="service-desc" type="application/json" href="/api">
                </head>
                <body>
                  <div id="swagger-ui"></div>
                  <script src="/api/ui/swagger-ui-bundle.js"></script>
                  <script>
                    window.ui = SwaggerUIBundle({
                      url: "/api",
                      dom_id: "#swagger-ui",
                      deepLinking: true,
                      tryItOutEnabled: true,
                      requestInterceptor: function (request) {
                        if (request.url === "/api" || request.url.endsWith("/api")) {
                          request.headers["Accept"] = "application/json";
                        }
                        return request;
                      }
                    });
                  </script>
                </body>
                </html>
                """;
    }
}
