package no.beint.thim.spring;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.MappingMatch;
import no.beint.thim.HtmlOutput;
import no.beint.thim.RenderContext;
import no.beint.thim.RequestDataValues;
import no.beint.thim.TemplateSet;
import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.mock.web.MockHttpServletMapping;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.resource.*;
import org.springframework.web.servlet.support.RequestDataValueProcessor;

import java.io.IOException;
import java.lang.classfile.AnnotationElement;
import java.lang.classfile.AnnotationValue;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.core.MethodParameter;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.method.support.ModelAndViewContainer;

import static org.junit.jupiter.api.Assertions.*;

class ThimRendererTest {
    @Test
    void autoConfigurationSuppliesObserverBeans() {
        var beans = new DefaultListableBeanFactory();
        var recording = new RecordingObserver();
        beans.registerSingleton("renderObserver", recording);
        var renderer = new ThimAutoConfiguration().thimRenderer(
                beans.getBeanProvider(RequestDataValueProcessor.class),
                beans.getBeanProvider(ThimRenderObserver.class)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> renderer.renderToString("model", Locale.ENGLISH)
        );

        assertEquals(List.of("started", "failed"), recording.events);
    }

    @Test
    void observesTheCompleteServletRenderAndIsolatesObserverFailures() throws IOException {
        var recording = new RecordingObserver();
        var renderer = new ThimRenderer(
                List.of(new RecordingTemplateSet()),
                null,
                List.of(new ThrowingObserver(), recording)
        );
        var request = new MockHttpServletRequest("GET", "/products/42");
        var response = new MockHttpServletResponse();

        renderer.render("model", request, response);

        assertEquals("rendered", response.getContentAsString());
        assertEquals(List.of("started", "succeeded"), recording.events);
        assertSame(recording.renders.getFirst(), recording.renders.getLast());
        var render = recording.renders.getFirst();
        assertEquals("java.lang.String", render.templateId());
        assertEquals(String.class, render.modelType());
        assertEquals(ThimRender.Mode.SERVLET_RESPONSE, render.mode());
        assertEquals("/products/42", render.requestUri());
    }

    @Test
    void observesStringRenderFailuresWithoutReplacingTheOriginalFailure() {
        var failure = new IllegalStateException("render failed");
        var recording = new RecordingObserver();
        var renderer = new ThimRenderer(
                List.of(new FailingTemplateSet(failure)),
                null,
                List.of(new ThrowingObserver(), recording)
        );

        var thrown = assertThrows(
                IllegalStateException.class,
                () -> renderer.renderToString("model", Locale.ENGLISH)
        );

        assertSame(failure, thrown);
        assertEquals(List.of("started", "failed"), recording.events);
        assertSame(failure, recording.failure);
        assertSame(recording.renders.getFirst(), recording.renders.getLast());
        var render = recording.renders.getFirst();
        assertEquals(ThimRender.Mode.STRING, render.mode());
        assertEquals("", render.requestUri());
    }

    @Test
    void observesTemplateSelectionFailures() {
        var recording = new RecordingObserver();
        var renderer = new ThimRenderer(List.of(), null, List.of(recording));

        var failure = assertThrows(
                IllegalArgumentException.class,
                () -> renderer.renderToString("model", Locale.ENGLISH)
        );

        assertEquals("No compiled template for java.lang.String", failure.getMessage());
        assertEquals(List.of("started", "failed"), recording.events);
        assertSame(failure, recording.failure);
    }

    @Test
    void rendersUrlFreeTemplateWithoutRequestProcessorAllocation() throws IOException {
        var templates = new RecordingTemplateSet();
        var renderer = new ThimRenderer(List.of(templates));
        var request = new MockHttpServletRequest();
        request.setContextPath("/app");
        request.setAttribute(
                ResourceUrlProviderExposingInterceptor.RESOURCE_URL_PROVIDER_ATTR,
                new ResourceUrlProvider()
        );
        var response = new MockHttpServletResponse();

        renderer.render("model", request, response);

        assertEquals(1, templates.supportsCalls);
        assertSame(RequestDataValues.NONE, templates.context.requestDataValues());
        assertEquals("/app", templates.context.contextPath());
        assertEquals("/asset.js", templates.context.requestDataValues().processUrl("/asset.js"));
        assertEquals("rendered", response.getContentAsString(StandardCharsets.UTF_8));
        assertEquals("text/html;charset=UTF-8", response.getContentType());
        assertEquals("rendered".getBytes(StandardCharsets.UTF_8).length, response.getContentLength());
    }

    @Test
    void appliesSpringContentVersionsWithoutAResponseEncodingFilter() throws Exception {
        var resourceUrlProvider = contentVersionResourceUrlProvider();
        var templates = new ResourceUrlTemplateSet("/assets/app.js?theme=dark#module");
        var renderer = new ThimRenderer(List.of(templates));
        var request = new MockHttpServletRequest();
        request.setContextPath("/app");
        request.setRequestURI("/app/");
        var response = new MockHttpServletResponse();

        new ResourceUrlProviderExposingInterceptor(resourceUrlProvider).preHandle(request, response, renderer);
        renderer.render("model", request, response);

        assertEquals(
                "/app/assets/app-bf072e9119077b4e76437a93986787ef.js?theme=dark#module",
                response.getContentAsString()
        );
    }

    @Test
    void doesNotDoubleVersionUrlsWhenAResponseEncodingFilterIsPresent() throws Exception {
        var resourceUrlProvider = contentVersionResourceUrlProvider();
        var renderer = new ThimRenderer(List.of(new ResourceUrlTemplateSet("/assets/app.js")));
        var request = new MockHttpServletRequest();
        request.setContextPath("/app");
        request.setRequestURI("/app/");
        var response = new MockHttpServletResponse();

        new ResourceUrlEncodingFilter().doFilter(request, response, (wrappedRequest, wrappedResponse) -> {
            wrappedRequest.setAttribute(
                    ResourceUrlProviderExposingInterceptor.RESOURCE_URL_PROVIDER_ATTR,
                    resourceUrlProvider
            );
            renderer.render(
                    "model",
                    (HttpServletRequest) wrappedRequest,
                    (HttpServletResponse) wrappedResponse
            );
        });

        assertEquals("/app/assets/app-bf072e9119077b4e76437a93986787ef.js", response.getContentAsString());
    }

    @Test
    void leavesUnresolvedAndExternalUrlsUnchanged() throws Exception {
        var request = new MockHttpServletRequest();
        request.setContextPath("/app");
        request.setRequestURI("/app/");
        request.setAttribute(
                ResourceUrlProviderExposingInterceptor.RESOURCE_URL_PROVIDER_ATTR,
                contentVersionResourceUrlProvider()
        );
        var values = SpringRequestDataValues.create(request, new MockHttpServletResponse(), null);

        assertEquals("/app/assets/missing.js", values.processUrl("/app/assets/missing.js"));
        assertEquals("https://cdn.example/app.js", values.processUrl("https://cdn.example/app.js"));
        assertEquals("https://assets/app.js", values.processUrl("https://assets/app.js"));
        assertEquals("//cdn.example/app.js", values.processUrl("//cdn.example/app.js"));
        assertEquals("//assets/app.js", values.processUrl("//assets/app.js"));
        assertEquals(
                "//assets/app.js?theme=dark#module",
                values.processUrl("//assets/app.js?theme=dark#module")
        );
    }

    @Test
    void resolvesWithOneLookupWhenTheServletHasNoPathPrefix() throws Exception {
        var lookups = new AtomicInteger();
        var request = new MockHttpServletRequest();
        request.setContextPath("/app");
        request.setRequestURI("/app/page");
        request.setHttpServletMapping(new MockHttpServletMapping("", "/", "dispatcher", MappingMatch.DEFAULT));
        request.setAttribute(
                ResourceUrlProviderExposingInterceptor.RESOURCE_URL_PROVIDER_ATTR,
                contentVersionResources(new ClassPathResource("static/"), lookups).provider()
        );
        var values = SpringRequestDataValues.create(request, new MockHttpServletResponse(), null);

        assertEquals(
                "/app/assets/app-bf072e9119077b4e76437a93986787ef.js?theme=dark",
                values.processUrl("/app/assets/app.js?theme=dark")
        );
        assertEquals(1, lookups.getAndSet(0));
        assertEquals("/app/assets/missing.js", values.processUrl("/app/assets/missing.js"));
        assertEquals(1, lookups.get());
    }

    @Test
    void skipsResourceUrlProviderLookupForNonMatchingApplicationUrls() throws Exception {
        var provider = new ResourceUrlProvider();
        var handler = new ResourceHttpRequestHandler();
        handler.setLocations(List.of(new ClassPathResource("static/")));
        handler.afterPropertiesSet();
        provider.setHandlerMap(Map.of(
                "/assets/**", handler,
                "/bedri/**", handler,
                "/apple-touch-icon*.png", handler,
                "/favicon.ico", handler
        ));

        var filter = SpringRequestDataValues.lookupFilter(provider);
        // Non-matching application links (including prefix-adjacent /bedrift/...) must short-circuit.
        assertFalse(filter.mightMatch("/app/invoices/42", 4, "/app/invoices/42".length()));
        assertFalse(filter.mightMatch("/app/bedrift/999999999?tab=roles", 4, "/app/bedrift/999999999".length()));
        assertFalse(filter.mightMatch("/app/favicon.icon", 4, "/app/favicon.icon".length()));

        // Matching directory prefix, directory root, partial filename prefix, and exact path must delegate.
        assertTrue(filter.mightMatch("/app/assets/app.js", 4, "/app/assets/app.js".length()));
        assertTrue(filter.mightMatch("/app/bedri", 4, "/app/bedri".length()));
        assertTrue(filter.mightMatch("/app/apple-touch-icon-180.png", 4, "/app/apple-touch-icon-180.png".length()));
        assertTrue(filter.mightMatch("/app/favicon.ico", 4, "/app/favicon.ico".length()));

        // A root wildcard handler disables short-circuiting and delegates every application URL.
        provider.setHandlerMap(Map.of("/**", handler));
        var wildcardFilter = SpringRequestDataValues.lookupFilter(provider);
        assertTrue(wildcardFilter.mightMatch("/app/invoices/42", 4, "/app/invoices/42".length()));
    }

    @Test
    void resolvesWithinTheServletPathOfAPathMapping() throws Exception {
        var request = new MockHttpServletRequest();
        request.setContextPath("/app");
        request.setServletPath("/web");
        request.setRequestURI("/app/web/page");
        request.setHttpServletMapping(new MockHttpServletMapping("page", "/web/*", "dispatcher", MappingMatch.PATH));
        request.setAttribute(
                ResourceUrlProviderExposingInterceptor.RESOURCE_URL_PROVIDER_ATTR,
                contentVersionResourceUrlProvider()
        );
        var values = SpringRequestDataValues.create(request, new MockHttpServletResponse(), null);

        assertEquals(
                "/app/web/assets/app-bf072e9119077b4e76437a93986787ef.js",
                values.processUrl("/app/web/assets/app.js")
        );
    }

    @Test
    void responseEncodesTheUrlAfterRequestDataValueProcessing() {
        var request = new MockHttpServletRequest();
        var response = new MockHttpServletResponse() {
            @Override
            public String encodeURL(@NonNull String url) {
                return "encoded:" + url;
            }
        };
        var values = SpringRequestDataValues.create(request, response, new PrefixingRequestDataValueProcessor());

        assertEquals("encoded:processed:/asset.js", values.processUrl("/asset.js"));
    }

    @Test
    void responseEncodesUrlsWithoutAProcessorOrResourceUrlProvider() {
        var request = new MockHttpServletRequest();
        var response = new MockHttpServletResponse() {
            @Override
            public String encodeURL(@NonNull String url) {
                return "encoded:" + url;
            }
        };
        var values = SpringRequestDataValues.create(request, response, null);

        assertEquals("encoded:/asset.js", values.processUrl("/asset.js"));
    }

    @Test
    void changedContentProducesANewUrlAndOnlyTheMatchingVersionServes(@TempDir Path resources) throws Exception {
        var asset = resources.resolve("app.js");
        Files.writeString(asset, "first", StandardCharsets.UTF_8);
        var first = contentVersionResources(new FileSystemResource(resources + "/"));
        var firstUrl = Objects.requireNonNull(first.provider().getForLookupPath("/assets/app.js"));

        assertResourceServed(first.handler(), firstUrl, "first");

        Files.writeString(asset, "second", StandardCharsets.UTF_8);
        var second = contentVersionResources(new FileSystemResource(resources + "/"));
        var secondUrl = Objects.requireNonNull(second.provider().getForLookupPath("/assets/app.js"));

        assertNotEquals(firstUrl, secondUrl);
        assertResourceServed(second.handler(), secondUrl, "second");
        assertThrows(NoResourceFoundException.class, () -> serve(second.handler(), firstUrl));
    }

    @Test
    void redirectReturnValueEncodesLocationThroughServletResponse() throws Exception {
        var handler = new ThimReturnValueHandler(new ThimRenderer(List.of()));
        var method = RedirectSample.class.getDeclaredMethod("redirect");
        var parameter = new MethodParameter(method, -1);

        var request = new MockHttpServletRequest("POST", "/app/save");
        request.setContextPath("/app");
        var response = new MockHttpServletResponse() {
            @Override
            public String encodeRedirectURL(@NonNull String url) {
                return url + ";jsessionid=abc";
            }
        };
        var container = new ModelAndViewContainer();

        handler.handleReturnValue(new ThimResult.Redirect("/done"), parameter, container, new ServletWebRequest(request, response));

        assertTrue(container.isRequestHandled());
        assertEquals("/app/done;jsessionid=abc", response.getRedirectedUrl());

        var externalResponse = new MockHttpServletResponse() {
            @Override
            public String encodeRedirectURL(@NonNull String url) {
                return "encoded:" + url;
            }
        };
        handler.handleReturnValue(
                new ThimResult.Redirect("https://example.com/ok"),
                parameter,
                new ModelAndViewContainer(),
                new ServletWebRequest(request, externalResponse)
        );
        assertEquals("encoded:https://example.com/ok", externalResponse.getRedirectedUrl());
    }

    @Test
    void cachesContextPathInSpringRequestDataValues() throws Exception {
        var contextPathCalls = new AtomicInteger();
        var request = new MockHttpServletRequest("GET", "/app/") {
            @Override
            public String getContextPath() {
                contextPathCalls.incrementAndGet();
                return "/app";
            }
        };
        request.setHttpServletMapping(new MockHttpServletMapping("", "/", "dispatcher", MappingMatch.DEFAULT));
        request.setAttribute(
                ResourceUrlProviderExposingInterceptor.RESOURCE_URL_PROVIDER_ATTR,
                contentVersionResourceUrlProvider()
        );
        var values = SpringRequestDataValues.create(request, new MockHttpServletResponse(), null);

        assertEquals("/app/assets/app-bf072e9119077b4e76437a93986787ef.js", values.processUrl("/app/assets/app.js"));
        assertEquals("/app/assets/missing.js", values.processUrl("/app/assets/missing.js"));
        assertEquals("https://cdn.example/app.js", values.processUrl("https://cdn.example/app.js"));
        assertEquals(1, contextPathCalls.get());
    }

    @Test
    void guardsWebMvcConfigurerBeanWithServletWebApplicationAndClassConditions() throws Exception {
        byte[] bytes;
        try (var input = ThimAutoConfiguration.class.getResourceAsStream("ThimAutoConfiguration.class")) {
            bytes = Objects.requireNonNull(input).readAllBytes();
        }
        var method = ClassFile.of().parse(bytes).methods().stream()
                .filter(candidate -> candidate.methodName().stringValue().equals("thimWebMvcConfigurer"))
                .findFirst()
                .orElseThrow();
        var annotations = method.findAttribute(Attributes.runtimeVisibleAnnotations()).orElseThrow().annotations();
        var webApp = annotations.stream()
                .filter(annotation -> annotation.classSymbol().descriptorString()
                        .equals("Lorg/springframework/boot/autoconfigure/condition/ConditionalOnWebApplication;"))
                .findFirst()
                .orElseThrow();
        var typeElement = webApp.elements().stream()
                .filter(element -> element.name().stringValue().equals("type"))
                .map(AnnotationElement::value)
                .map(AnnotationValue.OfEnum.class::cast)
                .findFirst()
                .orElseThrow();
        assertEquals("SERVLET", typeElement.constantName().stringValue());

        var onClass = annotations.stream()
                .filter(annotation -> annotation.classSymbol().descriptorString()
                        .equals("Lorg/springframework/boot/autoconfigure/condition/ConditionalOnClass;"))
                .findFirst()
                .orElseThrow();
        var classValues = onClass.elements().stream()
                .filter(element -> element.name().stringValue().equals("value"))
                .map(AnnotationElement::value)
                .map(AnnotationValue.OfArray.class::cast)
                .flatMap(array -> array.values().stream())
                .map(AnnotationValue.OfClass.class::cast)
                .map(value -> value.classSymbol().descriptorString())
                .toList();
        assertEquals(List.of("Lorg/springframework/web/servlet/config/annotation/WebMvcConfigurer;"), classValues);
    }

    private static final class RedirectSample {
        @SuppressWarnings("unused")
        ThimResult redirect() {
            return new ThimResult.Redirect("/done");
        }
    }

    private static final class RecordingTemplateSet implements TemplateSet {
        private int supportsCalls;
        private RenderContext context;

        @Override
        public boolean supports(Class<?> modelType) {
            supportsCalls++;
            return modelType == String.class;
        }

        @Override
        public boolean supportsReturnType(Class<?> returnType) {
            return supports(returnType);
        }

        @Override
        public boolean usesRequestDataValues(Class<?> modelType) {
            return false;
        }

        @Override
        public void render(Object model, RenderContext context, HtmlOutput output) throws IOException {
            this.context = context;
            var bytes = "rendered".getBytes(StandardCharsets.UTF_8);
            output.raw(bytes, 0, bytes.length);
        }
    }

    private static final class FailingTemplateSet implements TemplateSet {
        private final RuntimeException failure;

        private FailingTemplateSet(RuntimeException failure) {
            this.failure = failure;
        }

        @Override
        public boolean supports(Class<?> modelType) {
            return modelType == String.class;
        }

        @Override
        public void render(Object model, RenderContext context, HtmlOutput output) {
            throw failure;
        }
    }

    private static final class RecordingObserver implements ThimRenderObserver {
        private final java.util.ArrayList<String> events = new java.util.ArrayList<>();
        private final java.util.ArrayList<ThimRender> renders = new java.util.ArrayList<>();
        private Throwable failure;

        @Override
        public void started(ThimRender render) {
            events.add("started");
            renders.add(render);
        }

        @Override
        public void succeeded(ThimRender render) {
            events.add("succeeded");
            renders.add(render);
        }

        @Override
        public void failed(ThimRender render, Throwable failure) {
            events.add("failed");
            renders.add(render);
            this.failure = failure;
        }
    }

    private static final class ThrowingObserver implements ThimRenderObserver {
        @Override
        public void started(ThimRender render) {
            throw new IllegalStateException("observer start failed");
        }

        @Override
        public void succeeded(ThimRender render) {
            throw new IllegalStateException("observer success failed");
        }

        @Override
        public void failed(ThimRender render, Throwable failure) {
            throw new IllegalStateException("observer failure failed");
        }
    }

    private static ResourceUrlProvider contentVersionResourceUrlProvider() throws Exception {
        return contentVersionResources(new ClassPathResource("static/")).provider();
    }

    private static ContentVersionResources contentVersionResources(Resource location)
            throws Exception {
        return contentVersionResources(location, new AtomicInteger());
    }

    private static ContentVersionResources contentVersionResources(Resource location, AtomicInteger lookups)
            throws Exception {
        var resourceHandler = new ResourceHttpRequestHandler();
        resourceHandler.setLocations(List.of(location));
        resourceHandler.setResourceResolvers(List.of(
                new CountingResourceResolver(lookups),
                new VersionResourceResolver().addContentVersionStrategy("/**"),
                new PathResourceResolver()
        ));
        resourceHandler.afterPropertiesSet();
        var resourceUrlProvider = new ResourceUrlProvider();
        resourceUrlProvider.setHandlerMap(Map.of("/assets/**", resourceHandler));
        return new ContentVersionResources(resourceHandler, resourceUrlProvider);
    }

    private static void assertResourceServed(ResourceHttpRequestHandler handler, String url, String expected)
            throws Exception {
        var response = serve(handler, url);
        assertEquals(HttpServletResponse.SC_OK, response.getStatus());
        assertEquals(expected, response.getContentAsString(StandardCharsets.UTF_8));
    }

    private static MockHttpServletResponse serve(ResourceHttpRequestHandler handler, String url) throws Exception {
        var request = new MockHttpServletRequest("GET", url);
        request.setAttribute(
                HandlerMapping.PATH_WITHIN_HANDLER_MAPPING_ATTRIBUTE,
                url.substring("/assets".length())
        );
        var response = new MockHttpServletResponse();
        handler.handleRequest(request, response);
        return response;
    }

    private record CountingResourceResolver(AtomicInteger urlPathLookups) implements ResourceResolver {
        @Override
        public Resource resolveResource(
                HttpServletRequest request,
                @NonNull String requestPath,
                @NonNull List<? extends Resource> locations,
                @NonNull ResourceResolverChain chain
        ) {
            return chain.resolveResource(request, requestPath, locations);
        }

        @Override
        public String resolveUrlPath(
                @NonNull String resourcePath,
                @NonNull List<? extends Resource> locations,
                @NonNull ResourceResolverChain chain
        ) {
            urlPathLookups.incrementAndGet();
            return chain.resolveUrlPath(resourcePath, locations);
        }
    }

    private record ContentVersionResources(
            ResourceHttpRequestHandler handler,
            ResourceUrlProvider provider
    ) {
    }

    private record ResourceUrlTemplateSet(String url) implements TemplateSet {

        @Override
        public boolean supports(Class<?> modelType) {
            return modelType == String.class;
        }

        @Override
        public boolean supportsReturnType(Class<?> returnType) {
            return supports(returnType);
        }

        @Override
        public void render(Object model, RenderContext context, HtmlOutput output) throws IOException {
            output.text(context.requestDataValues().processUrl(context.contextPath() + url));
        }
    }

    private static final class PrefixingRequestDataValueProcessor implements RequestDataValueProcessor {
        @Override
        public String processAction(@NonNull HttpServletRequest request, @NonNull String action, String method) {
            return action;
        }

        @Override
        public String processFormFieldValue(@NonNull HttpServletRequest request, String name, String value, String type) {
            return value;
        }

        @Override
        public Map<String, String> getExtraHiddenFields(@NonNull HttpServletRequest request) {
            return Map.of();
        }

        @Override
        public String processUrl(@NonNull HttpServletRequest request, @NonNull String url) {
            return "processed:" + url;
        }
    }
}
