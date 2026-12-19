package no.beint.thim;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class UrlEncodingTest {
    private enum Mode { FAST_TRACK }

    @Test
    void encodesPathSegmentsAndQueryValues() {
        assertEquals("simple-1.2_3~", UrlEncoding.pathSegment("simple-1.2_3~"));
        assertEquals("a%20b%2Fc", UrlEncoding.pathSegment("a b/c"));
        assertEquals("%C3%A6%C3%B8%C3%A5%E2%9C%93%F0%9F%98%80", UrlEncoding.query("æøå✓😀"));
        assertEquals("%EF%BF%BD", UrlEncoding.query("\uD800"));
        assertEquals("FAST_TRACK", UrlEncoding.pathSegment(Mode.FAST_TRACK));
    }

    @Test
    void appendsQueryParametersDirectly() {
        var url = new StringBuilder("/items");
        UrlEncoding.appendQuery(url, "q", "a b&c");
        UrlEncoding.appendQuery(url, "empty", null);
        UrlEncoding.appendQuery(url, "tag", List.of("x", "y/z"));
        UrlEncoding.appendQuery(url, "k v", new String[] {"1", null, "æ"});
        assertEquals("/items?q=a%20b%26c&tag=x&tag=y%2Fz&k%20v=1&k%20v=%C3%A6", url.toString());
    }
}
