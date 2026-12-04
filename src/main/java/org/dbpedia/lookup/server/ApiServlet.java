package org.dbpedia.lookup.server;

import java.io.IOException;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * {@code GET /api}: the OpenAPI description of the whole API. The format follows the
 * {@code Accept} header: JSON by default, YAML on request, and an interactive documentation page
 * (Swagger UI) for browsers.
 */
public class ApiServlet extends HttpServlet {

    private static final long serialVersionUID = 1L;

    enum Format {
        JSON("application/json"), YAML("application/yaml"), HTML("text/html");

        final String contentType;

        Format(String contentType) {
            this.contentType = contentType;
        }
    }

    private OpenApiDocument document;

    @Override
    public void init() throws ServletException {
        document = (OpenApiDocument) getServletContext().getAttribute(LookupServer.ATTRIBUTE_OPENAPI);
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        resp.setHeader("Vary", "Accept");
        Format format = negotiate(req.getHeader("Accept"));
        if (format == null) {
            Http.error(resp, HttpServletResponse.SC_NOT_ACCEPTABLE,
                    "GET /api is available as application/json, application/yaml or text/html");
            return;
        }

        resp.setStatus(HttpServletResponse.SC_OK);
        resp.setCharacterEncoding("UTF-8");
        resp.setContentType(format.contentType);
        try (PrintWriter out = resp.getWriter()) {
            switch (format) {
                case YAML:
                    out.print(document.yaml());
                    break;
                case HTML:
                    out.print(SwaggerUiServlet.page());
                    break;
                default:
                    out.print(document.json());
                    break;
            }
        }
    }

    /**
     * Picks the format for an Accept header: the highest q-value wins; on a tie the more specific
     * media range wins (exact type over {@code type/*} over {@code *}{@code /*}), then the one
     * listed first. No header means JSON; null means nothing acceptable.
     */
    static Format negotiate(String accept) {
        if (accept == null || accept.isBlank()) {
            return Format.JSON;
        }
        Format best = null;
        double bestQ = 0;
        int bestSpecificity = -1;

        for (String part : accept.split(",")) {
            String[] pieces = part.trim().split(";");
            String range = pieces[0].trim().toLowerCase(Locale.ROOT);
            double q = 1;
            for (int i = 1; i < pieces.length; i++) {
                String param = pieces[i].trim();
                if (param.startsWith("q=")) {
                    try {
                        q = Double.parseDouble(param.substring(2));
                    } catch (NumberFormatException e) {
                        q = 0;
                    }
                }
            }
            if (q <= 0) {
                continue;
            }
            for (Match match : matches(range)) {
                if (q > bestQ || (q == bestQ && match.specificity > bestSpecificity)) {
                    best = match.format;
                    bestQ = q;
                    bestSpecificity = match.specificity;
                }
            }
        }
        return best;
    }

    private static final class Match {
        final Format format;
        final int specificity;

        Match(Format format, int specificity) {
            this.format = format;
            this.specificity = specificity;
        }
    }

    private static List<Match> matches(String range) {
        List<Match> result = new ArrayList<>();
        switch (range) {
            case "application/json":
            case "application/vnd.oai.openapi+json":
                result.add(new Match(Format.JSON, 2));
                break;
            case "application/yaml":
            case "application/x-yaml":
            case "text/yaml":
            case "application/vnd.oai.openapi":
                result.add(new Match(Format.YAML, 2));
                break;
            case "text/html":
            case "application/xhtml+xml":
                result.add(new Match(Format.HTML, 2));
                break;
            case "application/*":
                result.add(new Match(Format.JSON, 1));
                break;
            case "text/*":
                result.add(new Match(Format.HTML, 1));
                break;
            case "*/*":
                result.add(new Match(Format.JSON, 0));
                break;
            default:
                break;
        }
        return result;
    }
}
