package org.dbpedia.lookup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.lang.reflect.Proxy;
import java.util.Map;

import org.junit.Test;

import jakarta.servlet.http.HttpServletRequest;

public class RequestUtilsTest {

    private static HttpServletRequest request(Map<String, String> parameters) {
        return (HttpServletRequest) Proxy.newProxyInstance(HttpServletRequest.class.getClassLoader(),
                new Class<?>[] { HttpServletRequest.class }, (proxy, method, args) -> {
                    if (method.getName().equals("getParameter")) {
                        return parameters.get(args[0]);
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    @Test
    public void preservesDecodedParameters() {
        for (String value : new String[] { "C++", "100%", "%2B", "a+b & café" }) {
            assertEquals(value, RequestUtils.getStringParameter(request(Map.of("query", value)),
                    new String[] { "QueryString", "query" }, null));
        }
    }

    @Test
    public void preservesAliasOrderAndDefaults() {
        assertEquals("first", RequestUtils.getStringParameter(request(Map.of("QueryString", "first", "query", "second")),
                new String[] { "QueryString", "query" }, "default"));
        assertNull(RequestUtils.getStringParameter(request(Map.of()), new String[] { "query" }, null));
    }
}
