package no.beint.thim.spring;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.MappingMatch;
import no.beint.thim.RequestDataValues;
import org.springframework.web.servlet.resource.ResourceUrlProvider;
import org.springframework.web.servlet.resource.ResourceUrlProviderExposingInterceptor;
import org.springframework.web.servlet.support.RequestDataValueProcessor;

import java.util.ArrayList;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

final class SpringRequestDataValues implements RequestDataValues {
    private static volatile CachedLookupFilter cachedLookupFilter;

    private final HttpServletRequest request;
    private final HttpServletResponse response;
    private final RequestDataValueProcessor processor;
    private final ResourceUrlProvider resourceUrlProvider;
    private final LookupFilter lookupFilter;
    private final boolean lookupPathIsWithinApplication;
    private final String contextPath;
    private final String contextPathSlash;

    static RequestDataValues create(
            HttpServletRequest request,
            HttpServletResponse response,
            RequestDataValueProcessor processor
    ) {
        var resourceUrlProvider = resourceUrlProvider(request);
        return new SpringRequestDataValues(request, response, processor, resourceUrlProvider);
    }

    private SpringRequestDataValues(
            HttpServletRequest request,
            HttpServletResponse response,
            RequestDataValueProcessor processor,
            ResourceUrlProvider resourceUrlProvider
    ) {
        this.request = Objects.requireNonNull(request);
        this.response = Objects.requireNonNull(response);
        this.processor = processor;
        this.resourceUrlProvider = resourceUrlProvider;
        this.lookupFilter = resourceUrlProvider == null ? null : lookupFilter(resourceUrlProvider);
        this.lookupPathIsWithinApplication = lookupPathIsWithinApplication(request);
        this.contextPath = Objects.requireNonNullElse(request.getContextPath(), "");
        this.contextPathSlash = this.contextPath + "/";
    }

    @Override
    public String processUrl(String url) {
        var processed = processor == null ? url : processor.processUrl(request, url);
        if (processed == null) processed = url;
        if (resourceUrlProvider != null && isApplicationUrl(processed)) {
            // Without a servlet path, Spring's lookup path is the path within the application, which the
            // context-path boundary gives directly; getForRequestUrl would only repeat the same lookup.
            var resolved = lookupPathIsWithinApplication ? null : resourceUrlProvider.getForRequestUrl(request, processed);
            // A root lookup path ("/") can match the first slash in a context-prefixed
            // request URL. Thim application URLs have a known context-path boundary.
            if (resolved == null) resolved = resolveApplicationUrl(processed);
            if (resolved != null) processed = resolved;
        }
        return response.encodeURL(processed);
    }

    private boolean isApplicationUrl(String url) {
        return !url.startsWith("//") && url.startsWith(contextPathSlash);
    }

    private String resolveApplicationUrl(String url) {
        var pathStart = contextPath.length();
        var pathEnd = url.length();
        var queryIndex = url.indexOf('?');
        if (queryIndex >= 0) pathEnd = queryIndex;
        var fragmentIndex = url.indexOf('#');
        if (fragmentIndex >= 0) pathEnd = Math.min(pathEnd, fragmentIndex);
        if (lookupFilter != null && !lookupFilter.mightMatch(url, pathStart, pathEnd)) {
            return null;
        }
        var resolved = resourceUrlProvider.getForLookupPath(url.substring(pathStart, pathEnd));
        return resolved == null ? null : contextPath + resolved + url.substring(pathEnd);
    }

    static LookupFilter lookupFilter(ResourceUrlProvider provider) {
        var patterns = provider.getHandlerMap().keySet();
        var cached = cachedLookupFilter;
        if (cached != null && cached.provider == provider && cached.patterns.equals(patterns)) {
            return cached.filter;
        }
        var snapshot = Set.copyOf(patterns);
        var filter = LookupFilter.compile(snapshot);
        cachedLookupFilter = new CachedLookupFilter(provider, snapshot, filter);
        return filter;
    }

    private record CachedLookupFilter(
            ResourceUrlProvider provider,
            Set<String> patterns,
            LookupFilter filter
    ) {}

    static final class LookupFilter {
        private static final LookupFilter MATCH_ALL = new LookupFilter(true, new String[0], new String[0], new String[0]);
        private static final LookupFilter MATCH_NONE = new LookupFilter(false, new String[0], new String[0], new String[0]);

        private final boolean matchAll;
        private final String[] dirPrefixes;
        private final String[] rawPrefixes;
        private final String[] exactPaths;

        private LookupFilter(boolean matchAll, String[] dirPrefixes, String[] rawPrefixes, String[] exactPaths) {
            this.matchAll = matchAll;
            this.dirPrefixes = dirPrefixes;
            this.rawPrefixes = rawPrefixes;
            this.exactPaths = exactPaths;
        }

        static LookupFilter compile(Set<String> patterns) {
            if (patterns.isEmpty()) return MATCH_NONE;
            var dirPrefixes = new ArrayList<String>();
            var rawPrefixes = new ArrayList<String>();
            var exactPaths = new ArrayList<String>();
            for (var pattern : patterns) {
                if (pattern == null || !pattern.startsWith("/")) return MATCH_ALL;
                var wild = firstWildcard(pattern);
                if (wild < 0) {
                    exactPaths.add(pattern);
                } else if (wild <= 1) {
                    return MATCH_ALL;
                } else {
                    var prefix = pattern.substring(0, wild);
                    if (prefix.endsWith("/")) {
                        dirPrefixes.add(prefix);
                    } else {
                        rawPrefixes.add(prefix);
                    }
                }
            }
            return new LookupFilter(
                    false,
                    dirPrefixes.toArray(String[]::new),
                    rawPrefixes.toArray(String[]::new),
                    exactPaths.toArray(String[]::new)
            );
        }

        private static int firstWildcard(String pattern) {
            for (var i = 0; i < pattern.length(); i++) {
                var c = pattern.charAt(i);
                if (c == '*' || c == '?' || c == '{') return i;
            }
            return -1;
        }

        boolean mightMatch(String url, int start, int end) {
            if (matchAll) return true;
            var len = end - start;
            for (var prefix : dirPrefixes) {
                var plen = prefix.length();
                if (len >= plen && url.regionMatches(true, start, prefix, 0, plen)) return true;
                if (len == plen - 1 && url.regionMatches(true, start, prefix, 0, plen - 1)) return true;
            }
            for (var prefix : rawPrefixes) {
                var plen = prefix.length();
                if (len >= plen && url.regionMatches(true, start, prefix, 0, plen)) return true;
            }
            for (var exact : exactPaths) {
                if (len == exact.length() && url.regionMatches(true, start, exact, 0, len)) return true;
            }
            return false;
        }
    }

    // Mirrors UrlPathHelper, which skips servlet path determination for these mappings.
    private static boolean lookupPathIsWithinApplication(HttpServletRequest request) {
        var mapping = request.getHttpServletMapping();
        var match = mapping == null ? null : mapping.getMappingMatch();
        return match != null && (match != MappingMatch.PATH || "/*".equals(mapping.getPattern()));
    }

    private static ResourceUrlProvider resourceUrlProvider(HttpServletRequest request) {
        var provider = request.getAttribute(ResourceUrlProviderExposingInterceptor.RESOURCE_URL_PROVIDER_ATTR);
        return provider instanceof ResourceUrlProvider resourceUrlProvider ? resourceUrlProvider : null;
    }

    @Override
    public String processAction(String action, String method) {
        if (processor == null) return action;
        var processed = processor.processAction(request, action, method);
        return processed == null ? action : processed;
    }

    @Override
    public String processFormFieldValue(String name, String value, String type) {
        if (processor == null) return value;
        var processed = processor.processFormFieldValue(request, name, value, type);
        return processed == null ? value : processed;
    }

    @Override
    public Map<String, String> extraHiddenFields() {
        if (processor == null) return Map.of();
        var fields = processor.getExtraHiddenFields(request);
        return fields == null ? Map.of() : fields;
    }
}
