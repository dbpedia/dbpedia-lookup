package org.dbpedia.lookup.server;

import java.io.IOException;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Adds {@code Link: </api>; rel="service-desc"} (RFC 8631) to every API response, so a client
 * that knows any endpoint finds the OpenAPI description. The Swagger UI assets are skipped.
 */
public class ServiceDescriptionLinkFilter implements Filter {

    public static final String LINK = "</api>; rel=\"service-desc\"";

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        String path = ((HttpServletRequest) request).getRequestURI();
        if (!path.startsWith(SwaggerUiServlet.PATH + "/")) {
            ((HttpServletResponse) response).setHeader("Link", LINK);
        }
        chain.doFilter(request, response);
    }
}
