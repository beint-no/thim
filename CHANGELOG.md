# Changelog

## 0.20.0 - 2026-12-13

- Icons no longer get `aria-hidden="true"`: `<ui:icon-NAME/>` draws the SVG file with only `class="icon"` and `data-icon="NAME"` added, and any other attribute in the file (including its own `aria-hidden`) is kept as written. Each drawn icon is 19 bytes smaller.

## 0.19.2 - 2026-12-12

- Reduce temporary allocations when the compiler expands fragments and components. Generated renderers and runtime APIs are unchanged.
- Rescan files in TestKit scenarios that edit inputs between builds. Verify rendering with deterministic output assertions and measure speed with JMH.

## 0.19.1 - 2026-12-12

- `thimCssUsageCheck` counts the `icon` class as used in a module with files in `templates/icons/`, since Thim writes `class="icon"` on every icon it draws. A module whose only use of `.icon` was its old hand-written icon components no longer fails with an unused `icon` class.

## 0.19.0 - 2026-12-12

- `th:switch="${value}"` renders the one direct child whose `th:case` names the value's enum constant (`th:case="SENT, PAID"` names several). The value must be a non-null enum, and the cases must name every constant exactly once: a missing, unknown or repeated constant fails the build (`THIM-SWITCH-EXHAUSTIVE`, `THIM-SWITCH-CASE`, `THIM-SWITCH-TYPE`). Component calls and `th:replace` accept `th:case`.
- `${this}` is the props object inside a component definition (and the page model elsewhere), so a component whose props are an enum can switch on it.
- Icons are files in `templates/icons/`, with no setting. `NAME.svg` is the component `<ui:icon-NAME/>`, drawn as that SVG with `class="icon" data-icon="NAME" aria-hidden="true"`. The module also gets the `enum Icon` in its first model package, with one constant per file, and `<ui:icon th:props="${icon}"/>` draws the one that code chooses. `thimIconUsageCheck`, part of `check`, fails on icon files that no template draws and no production class chooses (`THIM-ICON-UNUSED`). Bad file names and files that are not one `<svg>` fail compilation (`THIM-ICON-NAME`, `THIM-ICON-FILE`).

## 0.18.1 - 2026-12-12

- Place query parameters before the fragment in `@{...}` links and use `&` when the URL already contains a query.
- Preserve controller arguments named `url` in generated Kotlin routes. Count route name collisions in one pass.
- Support `drawable` and `focusgroupstart` as boolean attributes and recognize `@view-transition` in CSS checks.

## 0.18.0 - 2026-12-10

Five rules that always fail the build and have no setting:

- `THIM-INLINE-STYLE`: a `style` attribute may only set custom properties (`style="--progress: 40%"`).
- `THIM-STYLE-ELEMENT`: no `<style>` elements in templates.
- `THIM-INLINE-HANDLER`: no `on*`, `hx-on:*` or `javascript:` attributes.
- `THIM-INLINE-SCRIPT`: a `<script>` needs `src` unless its `type` is a data type such as `application/json`.
- `thimCssUsageCheck` rejects `!important` in first-party CSS.

Templates under `templates/email/` are email documents and may carry `style` attributes and `<style>` elements.

## 0.17.0 - 2026-12-10

- `failOnUnstyledCss` now defaults to `true`, like every other Thim check. A module with class tokens that have no CSS sets `failOnUnstyledCss.set(false)`.

## 0.16.4 - 2026-12-02

- Short-circuit `SpringRequestDataValues.resolveApplicationUrl` against cached literal static handler prefixes before calling `ResourceUrlProvider.getForLookupPath`, avoiding per-link `AntPathMatcher` tokenization on non-static application URLs.

## 0.16.3 - 2026-12-01

- Update the template compiler to KSP 2.3.14, SnakeYAML Engine 3.2 and kotlinx.coroutines 1.11.0.

## 0.16.2 - 2026-11-27

- Preserve generic type arguments (e.g. `kotlin.collections.List<kotlin.String>`) and recursively filter unsupported URL types (e.g. `List<MultipartFile>`) in `thimExtractExternalRoutes`, falling back to `<*>` for raw `Collection`/`List`/`Set` signatures so `-java-parameters` sibling modules always produce valid Kotlin route builders.
- Switch `thimExtractExternalRoutes` classpath input from `@Classpath` to `@CompileClasspath` and scan inputs in parallel with lightweight Class-File parsing options, keeping external route extraction `UP-TO-DATE` across body-only edits in sibling modules.

## 0.16.1 - 2026-11-26

- Make `ThimCssUsageCheck.DEFAULT_IGNORED_CSS_VARIABLE_PREFIXES` public.

## 0.16.0 - 2026-11-26

- Reject self-closing HTML5 custom elements (`<*-* />` without a namespace colon) in `TemplateParser` with `THIM-HTML-SELF-CLOSING-CUSTOM-ELEMENT`, while keeping `<th:block .../>` and namespaced server components `<ui:button .../>` allowed.
- Strengthen `thimCssUsageCheck` to detect dead `#id` selectors in first-party CSS (excluding hex colors and declaration blocks), unused first-party CSS custom properties (`--*`, gated by `failOnUnusedCssVariables` and `ignoredCssVariablePrefixes`), and per-module unstyled static HTML classes (`failOnUnstyledCss`, `checkedCssClassPrefixes`, and `externalCss`), plus `runtimeIds` aggregation.
- Add build-wide `thimIdReferenceCheck` (wired to `check` and `thimCheck`, gated by `failOnBrokenIdReferences`) to validate static `#id` references in HTML templates (including partials) and first-party JS (`hx-target`, `hx-include`, `hx-indicator`, `hx-status:*`, `popovertarget`, `document.getElementById`, and `querySelector`) against all declared IDs across the build.
- Add cross-module Spring MVC route discovery (`thimExtractExternalRoutes` using JDK 27 `java.lang.classfile.ClassFile`) passed via `thim.externalRoutes` into `RouteCatalog.load`, enabling `validateRoutes` and `generateRoutes` across sibling project modules with configuration cache and Isolated Projects support.

## 0.15.0 - 2026-11-19

- Add dependency-free `no.beint.thim.TemplateRenderer` in `runtime` so non-web/email modules can render compiled templates without depending on `spring-webmvc`.
- Preserve `th:if`, `th:unless`, and `th:each` directives on `th:replace` elements (wrapping expanded fragments in `<th:block>` and rejecting unexpected `th:*` directives with `THIM-REPLACE-ATTRIBUTE`).
- Fix `Scope.recordRootProperty` inside server components so `th:field` and `th:errors` mark the page model's `errors` property as used under `strictModels = true`.
- Emit typed parameters directly on split `renderPart*` helper methods to avoid `-Xlint:unchecked -Werror` failures with generic captured bindings.
- Allow message-only modules to compile without a dummy `templates/` directory, allow nullable `SafeHtml?` in `th:utext`, and harden `TrustedUrl` against ASCII control characters, leading/trailing whitespace, and `data:image/svg+xml` / `data:application/xhtml+xml`.
- Fix generic property resolution (`asMemberOf`), private/internal property visibility handling, Kotlin `is*` getter naming, regex replacement escaping in fragment arguments, and single-quoted attribute trimming.
- Chunk `index()`, `isSupertypeOfModel()`, and `renderSubtype()` in `RegistryGenerator` to stay under HotSpot's 8,000-byte JIT method limit for large applications.
- Cache `contextPath` in `SpringRequestDataValues`, call `encodeRedirectURL` on `ThimResult.Redirect`, guard `ThimWebMvcConfigurer` with servlet-web conditionals, scope KSP inputs in `ThimPlugin` to `kspKotlin`, and update standalone `ThimCompile` flags to JDK 27 / Kotlin 2.5.

## 0.14.1 - 2026-11-17

- Reuse the set of reserved component directives during template compilation. On the ReAI web-app
  template corpus, the fragment-expansion benchmark allocated 18.7% fewer bytes per pass.

## 0.14.0 - 2026-11-17

- Add compiled server components: named `th:component` definitions, Kotlin class and
  Java record `th:props`, and required, optional and fallback content slots using
  `th:slot` / `th:fill`. Calls are inlined into generated renderers without a browser
  runtime or runtime component lookup.
- Check exact props types, nullability, component scope isolation, slot names and
  requirements, recursion, and discarded content at build time. Caller content keeps
  its lexical loop and form context; fallback content uses the component's props.
- Preserve existing URL, escaping, translation, native form and complete-document
  checks across component boundaries, including components rendering the document root.
- Add component correctness, failing-application compilation, byte-identical rendering,
  large-renderer capture and performance regression tests, plus forked JMH comparisons
  against direct HTML and compile-time fragment composition.


- Update KSP to 2.3.13, the version the Gradle plugin applies to consumers and uses for the
  standalone compiler. It keeps library caches between KSP rounds and speeds up incremental
  classpath scanning.
- Compile Thim's Kotlin for JVM 27, matching its Java code; Kotlin 2.5 adds the JVM 27 target.

## 0.13.3 - 2026-11-01

- Resolve each application URL with one Spring resource lookup instead of two when the dispatcher
  servlet has no path prefix (the Spring Boot default). Links that are not static resources, the
  common case, were matched against every resource handler pattern twice; ReAI's production profile
  spent 1.7% of its CPU in these lookups. Servlet path mappings keep the previous resolution.
- Run the standalone template compiler (projects without the Kotlin JVM plugin) with `kotlin-stdlib`
  2.5.0-Beta2, the Kotlin version Thim is built with; 0.13.2 still used 2.4.21. Kotlin and KSP versions
  now come from `gradle.properties` for both the build and the Gradle plugin, so they cannot drift apart.

## 0.13.2 - 2026-10-31

- Share locale-selection code across fixed-message factories, keeping one cached resolver per message.
  ReAI translation-edit builds measured 15.1 s → 9.1 s; generated message bytecode shrank by 12%.
  Public factories, annotation references, translations and locale fallbacks are unchanged.

## 0.13.1 - 2026-10-11

- Update Kotlin to 2.4.21. In projects without the Kotlin JVM plugin, the Gradle plugin now runs
  the standalone template compiler with `kotlin-stdlib` 2.4.21.

## 0.13.0 - 2026-09-23

- Split the generated registry's `render` dispatch into chunks of at most 256 templates and move the
  subclass `instanceof` fallback and the `supportsReturnType` supertype chain into their own methods.
  With about 215 or more templates, the single dispatch method exceeded HotSpot's 8000-byte limit for
  JIT compilation and stayed interpreted: ReAI's web-app registry (353 templates, 13,137 bytes) paid
  about 190 ns per render versus about 10 ns for the split form. Every dispatch method is now far
  below the limit at any application size. Rendered output is unchanged.
- Remove `HtmlOutput.url(TrustedUrl)`. Generated renderers never called it, and calling it directly
  skipped the context-path resolution that `TrustedUrl` values receive in templates.
- Compile identifier and route-joining regular expressions once instead of once per catalog key,
  template or route.
- Update KSP to 2.3.12 (the version the Gradle plugin applies to consumers), Spring Framework to
  7.0.9 and Spring Boot to 4.1.1, matching the consumers' Boot version, and JUnit to 6.1.3.

## 0.12.2 - 2026-09-19

- Avoid copying and reformatting generated renderer sources; write their final indentation directly.
- Reuse path-to-route matches within one compilation while still validating each use's HTTP method, enum coverage, and source location. Generated output and runtime behavior are unchanged.

## 0.12.1 - 2026-09-19

- Cache repeated KSP property and accessor discovery within one processor invocation; generated output, diagnostics, and runtime behavior are unchanged.

## 0.12.0 - 2026-09-19

- Generate renderers into a fixed set of 32 source files chosen by a stable hash of the
  page-model name, each with its own static resource, instead of one source file holding
  every renderer. Renderers no longer reference the registry, so an unchanged file
  regenerates byte-identical output and Gradle's incremental Java compilation recompiles
  only the file whose template changed plus the registry. In ReAI a one-template edit now
  takes 4.3 s end to end instead of 10.4–12.1 s (`compileJava` 6.2 s → 0.3 s, `compileKotlin`
  1.1 s → 0.09 s), and a full `compileJava` takes 2.8 s. Rendered HTML is byte-identical to
  0.11.2, checked by recorded golden renders. Generated renderer classes are now nested in
  `<Registry>Part<n>` holders and end in `Renderer`; they are package-private, not API.
  Static content is deduplicated per file rather than per module, so ReAI's resources grow
  from 1.6 MB to 2.8 MB.

## 0.11.2

- Dispatch generated template registries through a class index instead of linear `==` and
  `instanceof` chains. With 422 page models the last model cost about 1.1 µs per request;
  every model now resolves in a few nanoseconds. Subclasses of open models still fall back
  to the previous `instanceof` chain. The new registry also compiles faster: ReAI's
  `compileJava` for 344 renderers fell from 10.8 s to 6.3 s.
- Write the message usage manifest whenever a catalog exists, so `generateMessages=false`
  keeps build-wide dead-key detection. A module can now render templates from a catalog
  whose typed factories another module generates instead of compiling a second factory class.
  The module-local unused check that previously ran at compile time is replaced by the
  build-wide `thimMessageUsageCheck`.
- Record the measurements behind these changes, and the buffer and text-encoding ideas
  that were rejected, in [the performance audit](https://github.com/beint-no/thim/blob/f5c44d30ddffb3cd9773d85cb5fb3287d089342a/PERFORMANCE_AUDIT.md).

## 0.11.1

- Build with a JDK 27 toolchain and publish `--release 27` artifacts; consumers need JDK 27.

## 0.11.0

- Keep settings integration in a separate artifact so Kotlin and KSP load on the consumer project classpath.
- Add the required `no.beint.thim.settings` settings plugin for build-wide validation under Isolated Projects.
- Exchange compiled outputs, CSS sources, usage sources and runtime CSS classes through declared project artifacts.
- Preserve shared-catalog validation across all production modules and root validation task/report locations.
- Make Kotlin compiler cache options relocatable while retaining absolute runtime paths.
- Upgrade KSP to 2.3.11 and migrate this repository's shared build configuration to isolated callbacks and a publishing convention.


## 0.10.2

- Generate direct literal returns for constant translations, avoiding a new string per lookup.
- Preserve locale fallback, message references, escaping, parameters, plural/select handling,
  and null-locale validation. Runtime and Spring adapter implementations are unchanged.
- Add message-resolution benchmarks and tests that compile and execute generated Java for
  both single-locale and regional/multilingual catalogs.

## 0.10.1

- Index template line starts instead of rescanning the source for every diagnostic location.
- Reuse each opening tag's immutable source location during parsing.
- Skip unnecessary fragment substitutions and reuse identifier patterns within one compilation.
- Format integers directly into the output buffer without temporary allocations.
- Add compiler benchmarks and regression coverage for mixed UTF-8/integer output, buffer boundaries,
  numeric extremes, destination failures, fragment bindings, and diagnostic positions.
- Validate HTMX 4 `QUERY` routes and align Kotlin module bytecode with the documented JDK 26 requirement.

The runtime and Spring adapter retain their public signatures. Release preflight includes clean builds
of ReAI, Utin, Eteo, and Ecomtools, identical generated output, and before/after packaged renderer checks.
See [the performance audit](https://github.com/beint-no/thim/blob/f5c44d30ddffb3cd9773d85cb5fb3287d089342a/PERFORMANCE_AUDIT.md) for measurements and validation scope.
