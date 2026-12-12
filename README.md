# Thim

Thim is a compile-time-safe server-side HTML renderer for Java and Kotlin applications. It validates templates against page models, messages and Spring routes, then generates direct Java renderers. Static HTML is stored as UTF-8 bytes and dynamic values are encoded for their output context.

Thim requires JDK 27 or newer. Its optional MVC adapter targets Spring Framework 7 and Spring Boot 4.

## Build setup

Apply `no.beint.thim.settings` in the settings file, as shown below, to enable build-wide message and CSS validation.
For Kotlin consumers, set `ksp.project.isolation.enabled=true` in `gradle.properties` so KSP uses compatible source wiring.

## Use

Name the page model after its template. `home.html` resolves to `HomePage`:

```html
<!doctype html>
<html>
<body>
    <h1 th:text="#{home.title}">Home</h1>
    <p th:text="${greeting}">Greeting</p>
</body>
</html>
```

Return the model directly from a controller. Kotlin data classes and Java records are both supported:

```kotlin
package no.example.page

data class HomePage(val greeting: String)

@GetMapping("/")
fun home() = HomePage("Hello")
```

```java
package no.example.page;

record HomePage(String greeting) {}

@GetMapping("/")
HomePage home() {
    return new HomePage("Hello");
}
```

Apply the settings plugin once in `settings.gradle.kts`. It lets Gradle collect classes and source inputs
through declared project dependencies, including modules that do not compile templates:

```kotlin
pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    id("no.beint.thim.settings") version "0.19.1"
}
```

Then apply the project plugin after the Kotlin JVM plugin in Kotlin modules:

```kotlin
plugins {
    kotlin("jvm")
    id("no.beint.thim")
}
```

Java modules need only the Java and Thim plugins:

```kotlin
plugins {
    java
    id("no.beint.thim")
}
```

The plugin supplies the dependency-free runtime and the build-time compiler, and tracks templates and messages as compilation inputs. When the Spring Boot plugin is present it also adds the Spring MVC adapter automatically, regardless of plugin application order. Plain Spring applications can opt in explicitly with `implementation("no.beint.thim:spring:0.19.1")`. Compiled template jars publish their registries through Java's service loader, so templates can live in any application module.

```kotlin
thim {
    generatedPackage.set("your.group.your_module.thim.generated")
    registryName.set("ThimTemplates")
    modelPackages.set(listOf("no.example.page"))
    generateRoutes.set(true)
}
```

Thim deliberately owns its default source layout: templates go in `src/main/resources/templates`, and message catalogs go in `src/main/resources/i18n`. Supported locales are inferred from the locale directories. Set `defaultLocale` only when it is not `en`. Override a source directory only for a migration or generated-source workflow.

The default model package is `<project group>.page`. Nested template names are part of the class name: `error/404.html` resolves to `Error404Page`. Fixed `th:replace` fragments and layouts are linked and inlined during compilation; fragment libraries need no page model.

Every page template must have a matching model by default. Unused messages, fragments and fragment parameters also fail the build by default. Set `strictTemplates`, `failOnUnusedMessages`, or `failOnUnusedFragments` to `false` only for a deliberate open-world or migration boundary.

Page models are strict by default: they must be immutable, render-only data. Thim rejects mutable or unused properties, `Any`/`Object`, maps, `MutableList`/`MutableSet` and other mutable collection types, raw or lazy collections, and persistence entities.

In strict mode, templates and message catalogs are compiler inputs and the Gradle plugin omits them from runtime resources. With `strictTemplates=false`, templates remain available to the runtime engine during migration; message catalogs are still compiled into renderers and omitted.

For gradual migration, keep the conventional template directory shared and configure only the exception:

```kotlin
thim {
    strictTemplates.set(false)
    failOnUnusedMessages.set(false)
    failOnUnusedFragments.set(false)
}
```

Migrate one controller and page model at a time. Copy the messages used by that page into the YAML catalog; keep legacy catalog entries temporarily when the old engine or an existing catalog linter still needs them. Once every page is compiled, remove the runtime engine and all three migration overrides.

Complete documents are checked for duplicate ids and broken `label`, ARIA and local-anchor references. Repeated static ids warn. Templates without an `<html>` root are treated as partials, so document-wide references are not checked.

Use `thimCheck` for template validation and application-wide dead-message and dead-CSS detection during development:

```shell
./gradlew thimCheck
./gradlew thimCheck --continuous
```

`thimCheck` runs the same validation as normal compilation. Java modules also write a report to `build/reports/thim/check.json`.

## Server components

Components are HTML templates linked at build time. They add no browser runtime,
custom elements, reflection, or runtime template lookup. Their props are ordinary
immutable Kotlin classes or Java records; constructors check required values and
supply defaults, and enums express the variants your UI actually supports.

Define components anywhere under `src/main/resources/templates`. Names have a
namespace, are unique within the module, and are resolved without imports:

```html
<!-- ui/button.html -->
<button th:component="ui:button" th:props="example.ui.ButtonProps"
        type="button" th:disabled="${disabled}">
    <th:block th:slot="default" required/>
</button>
```

```kotlin
package example.ui

data class ButtonProps(val disabled: Boolean = false)
```

Expose the props on the page model, then use the component:

```html
<ui:button th:props="${saveButton}">
    <span th:text="#{save}"/>
</ui:button>
```

`th:props` accepts one non-null property path of exactly the declared class. Missing,
wrong, nullable, and generic props fail compilation. Inside the definition, property
paths start at the props object. The component cannot reach the caller's page or
loop variables. Omit both `th:props` attributes for components that only need content.

Choose between variants with `th:switch`. Its value must be a non-null enum, every
direct child names one or more constants in `th:case`, and together they name each
constant exactly once. There is no default branch: adding a constant fails the build
until each template that switches over it handles the new one. Inside a component,
`${this}` is the props object, so a component can take an enum as its props:

```html
<th:block th:component="ui:status" th:props="example.Status" th:switch="${this}">
    <span th:case="DRAFT" class="badge">Draft</span>
    <span th:case="SENT, PAID" class="badge success">Sent</span>
</th:block>

<ui:status th:props="${invoice.status}"/>
```

Use named slots for structural composition:

```html
<section th:component="ui:card">
    <header><th:block th:slot="heading" required/></header>
    <div><th:block th:slot="default" required/></div>
    <footer><th:block th:slot="footer"/></footer>
</section>

<ui:card>
    <th:block th:fill="heading"><h2 th:text="${title}"/></th:block>
    <p th:text="${description}"/>
    <th:block th:fill="footer"><a th:href="${detailsUrl}">Details</a></th:block>
</ui:card>
```

Slot content keeps the **caller's** scope, including its loop variables, translations,
and form binding. An unfilled optional slot renders its definition's fallback
children in the **component's** scope. A required slot must be supplied and cannot
have fallback content. Unknown or duplicate fills and discarded default content are
build errors. `th:slot` and `th:fill` belong on `th:block`; their wrappers disappear.

Calls accept `th:each`, `th:if`, and `th:unless`, evaluated in caller scope before props
are bound. Components compose with other components and existing fragments. Finite
nesting through slots is supported; recursive definitions are rejected. Native
`th:field` controls retain their enclosing form context across a component boundary.

HTML and HTMX attributes belong on the definition, or come from typed props. They are
never silently forwarded from a call. URL and raw-HTML props retain the existing
`TrustedUrl` and `SafeHtml` checks. Use slots for markup rather than strings of HTML.

Component libraries need no conventional `*Page` model. Like fragments, unused
components fail the build under `failOnUnusedFragments`. Definitions are currently
local to one rendering module; this release does not introduce cross-jar component
linking, scoped CSS, automatic asset loading, or client hydration.

## Icons

An icon is a file, with no setting: `templates/icons/arrow-up.svg` (one `<svg>`, for
example straight from `npx svgo`) is the component `<ui:icon-arrow-up/>`. It renders
that SVG without `xmlns` and with `class="icon" data-icon="arrow-up" aria-hidden="true"`
added; style icons through `.icon`. File names are lowercase letters and digits
separated by single hyphens.

When code chooses the icon, use the generated `enum Icon` in the first model package.
It has one constant per file (`arrow-up.svg` is `Icon.ARROW_UP`), and
`<ui:icon th:props="${icon}"/>` draws the one a property holds:

```kotlin
data class InvoiceRow(val number: String, val icon: Icon)

InvoiceRow("1042", if (invoice.paid) Icon.CIRCLE_CHECK else Icon.CLOCK)
```

```html
<tr th:each="row : ${rows}"><td><ui:icon th:props="${row.icon}"/></td><td th:text="${row.number}"/></tr>
```

A missing icon is a compile error in either form. `check` runs `thimIconUsageCheck`,
which fails on an icon file that no template draws by name and no production class
chooses as an `Icon` constant (choosing by string with `Icon.valueOf` does not count).
Delete the file to remove the icon.

## Markup rules

Styling lives in stylesheets and behaviour in script files. These rules always fail the build and have no setting, so a page can be served under a strict Content-Security-Policy and markup cannot bypass a design token:

| Code | Rule |
|---|---|
| `THIM-INLINE-STYLE` | A `style` attribute may only set custom properties: `style="--progress: 40%"`. |
| `THIM-STYLE-ELEMENT` | No `<style>` elements. Link a stylesheet with `th:href="@{...}"`. |
| `THIM-INLINE-HANDLER` | No `on*` or `hx-on:*` attributes and no `javascript:` URLs. Attach listeners from a script file. |
| `THIM-INLINE-SCRIPT` | A `<script>` needs `src` or `th:src`. Blocks with a data `type`, such as `application/json`, are allowed. |

First-party CSS may not use `!important`; order the rule with `@layer` instead.

Templates under `templates/email/` are email documents. Mail clients ignore stylesheets, so they may carry `style` attributes and `<style>` elements. They may still not carry script.

## CSS usage and ID references

First-party CSS under `src/main/resources/static` is checked for dead class selectors, dead `#id` selectors, and unused custom properties (`--*`) by default. The root `thimCssUsageCheck` task aggregates HTML, Java, Kotlin, JavaScript and TypeScript production sources from every module in the Gradle build, so a stylesheet can be consumed by sibling modules without extra configuration. Vendor stylesheets and `node_modules` are not treated as application-owned CSS. Literal names and statically visible dynamic prefixes such as `r-chart-$index` count as usage; third-party custom property prefixes (`--wa-`, `--sl-`, `--adyen-`, `--tw-`, `--bs-`) are ignored by default and configurable via `ignoredCssVariablePrefixes`.

The task is part of both `check` and `thimCheck`. It writes `build/reports/thim/css-usage.json` and fails on unused first-party classes, `#id` selectors, or custom properties (disable custom property enforcement with `failOnUnusedCssVariables.set(false)`). Classes and IDs applied by an external runtime whose source is not in the build must be listed explicitly:

```kotlin
thim {
    runtimeCssClasses.addAll(listOf(
        "external-widget__container",
        "external-widget__button",
    ))
    runtimeIds.add("external-modal")
}
```

The reverse check requires every static HTML `class="..."` token in a module to exist in first-party CSS, optional `externalCss` files (such as generated Tailwind output), or `runtimeCssClasses`. A module that cannot meet that yet sets `failOnUnstyledCss.set(false)` and may still enforce specific prefixes with `checkedCssClassPrefixes.set(listOf("r-"))`.

The root `thimIdReferenceCheck` task (also wired into `check` and `thimCheck`, gated by `failOnBrokenIdReferences`, default `true`) validates static `#id` references across all templates (including partials) and first-party JavaScript — covering `hx-target`, `hx-include`, `hx-indicator`, `hx-status:*="target:#id"`, `popovertarget`, `document.getElementById("id")`, and `querySelector("#id")` — against declared IDs across the build (`id`, `th:field`, `th:id`, JS `.id` / `setAttribute('id', ...)`, and `runtimeIds`).

Use `cssUsage.from(...)` only for generated or nonstandard production source roots. Set `failOnUnusedCss` to `false` only for a module whose stylesheet consumers live outside the current Gradle build.

## Message catalogs

Thim compiles localized YAML catalogs into the generated renderer. SnakeYAML Engine is a compiler dependency only; parsing, key lookup and pattern interpretation never happen at request time.

The directory name is a canonical BCP 47 language tag. The relative YAML filename and nested mappings form the message namespace:

```text
src/main/resources/i18n/
├── en/
│   └── home.yaml
└── nb/
    └── home.yaml
```

Thus `home.yaml` owns the `home.*` namespace, while `account/profile.yaml` owns `account.profile.*`. Namespace collisions, inconsistent locale trees and invalid locale names fail compilation.

```yaml
# en/home.yaml
title: Thim {version}
introduction: |-
  Compile templates and translations together.
  Ship no runtime template engine.
inbox:
  _plural: unreadCount
  one: One unread message
  other: "{unreadCount} unread messages"
salutation:
  _select: audience
  MEMBER: Welcome back, {name}
  other: Welcome, {name}
```

Use named model properties in the template:

```html
<title th:text="#{home.title(version=${version})}">Thim</title>
<p th:text="#{home.inbox(unreadCount=${unreadCount})}">Unread messages</p>
```

`_plural` accepts the locale's reachable subset of `zero`, `one`, `two`, `few`, `many` and the required `other` category. Its argument must be a non-null integral property. `_select` requires a non-null string or enum and also requires `other`; enum variants must name real enum constants. Selections can be nested. All interpolated values are HTML-escaped; catalogs cannot produce raw HTML. Write `{{` or `}}` for a literal brace.

Every discovered locale must contain the same relative `.yaml` files, message keys and argument contracts. The default locale defines the contract. Missing translations, extra keys, misspelled placeholders, incompatible argument types and unused messages fail the build. Thim records template usage while compiling and then links it with generated factory calls and annotation references found in production project classes. Catalogs shared by modules are checked once across the complete Gradle build. Set `failOnUnusedMessages` to `false` only for a published catalog whose consumers live outside the current build. At runtime Thim chooses an exact available language tag, then an available language-only tag, then the default locale.

### Typed backend messages

Applications can use the same compiled catalog outside templates without runtime string keys or a second message bundle. Typed factories are generated automatically whenever a catalog exists:

```kotlin
thim {
    messagesName.set("WebAppMessages")
}
```

Thim generates one factory per catalog key. The first namespace component becomes a nested class, and remaining components form the method name:

```kotlin
val title = WebAppMessages.Home.title(version).resolve(locale)
val inbox = WebAppMessages.Home.inbox(unreadCount).resolve(locale)
```

Keys, argument names, argument kinds, locale branches, selects and plural rules are all compiled. Renaming a key or changing its arguments therefore breaks consumers at compilation rather than at runtime. Factories return `CompiledMessage`, which lets application code supply its current locale through a small framework-specific adapter. Resolution returns plain text, not HTML; generated template renderers still escape the result for its output context.

Argument-free messages also expose compile-time constant references for APIs such as Jakarta Bean Validation annotations, where Java only permits constant annotation arguments. For example, `message = WebAppMessages.Validation.requiredReference` produces a generated catalog-specific `{thim:…}` reference. Framework integration can recognize it with `WebAppMessages.isReference(...)` and resolve it through `WebAppMessages.resolveReference(..., locale)`. Removing the catalog entry or adding arguments removes the generated constant and breaks the consumer at compilation.

The generated class defaults to the registry name with a `Templates` suffix replaced by `Messages`, so `WebAppTemplates` produces `WebAppMessages`. Set `messagesName` to override it. Generating a factory does not count as usage: a key remains dead until a template, factory call, or annotation reference actually consumes it. Set `generateMessages` to `false` when a module only renders templates from a catalog whose factories another module in the same build already generates, or when it intentionally wants no typed backend API. The module still records its template usage for the build-wide dead-key check, so one catalog needs one factory class, not one per module.

Catalogs use a deliberately small YAML 1.2 profile: mappings and string scalars only. The failsafe schema means plain `no`, `true`, `12` and `2026-08-08` remain text. Duplicate keys, tags, anchors, aliases, sequences, multiple documents, empty catalogs and non-YAML files are rejected. Block scalars are supported for multiline copy. Only the lowercase `.yaml` extension is accepted.

Integer cardinal rules derived from [Unicode CLDR 49](https://unicode.org/cldr/charts/49/supplemental/language_plural_rules.html) are embedded for `af`, `bg`, `bs`, `ca`, `cs`, `cy`, `da`, `de`, `el`, `en`, `eo`, `es`, `et`, `eu`, `fi`, `fo`, `fr`, `ga`, `gd`, `gl`, `hr`, `hu`, `is`, `it`, `lt`, `lv`, `nb`, `nl`, `nn`, `no`, `pl`, `pt`, `ro`, `sk`, `sl`, `sq`, `sr`, `sv` and `sw`. A catalog that uses `_plural` with another language fails compilation rather than guessing.

## Typed controller routes

Kotlin applications can opt into controller-side route builders with `generateRoutes.set(true)`. The generated object is placed beside the template registry and replaces a `Templates` suffix with `Routes`: `WebAppTemplates` produces `WebAppRoutes`. Set `routesName` to override it.

```kotlin
val settings = WebAppRoutes.connections(
    additionalQueryParameters = mapOf("workspaceId" to 11, "connectWarning" to "partial"),
)
val campaign = WebAppRoutes.adsGoogleCampaign(campaignId = "42", customerId = "123")
```

Thim emits one function per distinct path pattern. Names come from literal path segments; path variables are omitted from the usual name and receive a `ById`-style suffix when needed to resolve a collision. A path variable is required and retains the controller parameter's scalar or enum type. Query parameters are nullable with a `null` default and are omitted when null. Values are percent-encoded with the same encoder used by `@{...}`.

Spring mapping metadata does not contain arbitrary query parameters. Thim includes parameters declared with `@RequestParam` as named arguments. URL-only parameters that are consumed indirectly, such as flash-message selectors or application-wide request context, can be supplied through `additionalQueryParameters`:

```kotlin
WebAppRoutes.connections(
    additionalQueryParameters = mapOf("workspaceId" to 11, "connectWarning" to "partial"),
)
```

Route generation is opt-in and currently available for Kotlin applications.

## Controller return values

A controller that always renders should return its page model directly. A controller that can render or redirect can use `ThimResult` for an explicit return type while page models remain dependency-free:

```kotlin
fun select(): ThimResult =
    if (failed) {
        ThimResult.Redirect(
            WebAppRoutes.connections(
                additionalQueryParameters = mapOf("connectWarning" to "connectionFailed"),
            ),
        )
    } else {
        ThimResult.Page(ConnectApiPage(/* ... */))
    }
```

`ThimResult.Page.model` has type `Any`, so page models remain dependency-free. The Spring adapter renders `Page` and sends the path in `Redirect` as an HTTP redirect.

Existing handlers declared as Kotlin `Any` or Java `Object` remain supported, but `ThimResult` documents mixed page/redirect outcomes more clearly.

## Render observation

Register `ThimRenderObserver` beans to observe every Spring render without replacing `ThimRenderer`. This covers typed controller returns, `ThimResult.Page`, explicit servlet rendering and `renderToString`. Each attempt reports start and exactly one success or failure callback around template selection, rendering, flushing and response writing.

`ThimRender.templateId` is the fully qualified runtime page-model class name, which is stable across application restarts and suitable for per-template metrics. `requestUri` is present for servlet rendering and empty for string rendering; use request URIs for diagnostics rather than metric tags because path values can have high cardinality. The same unique `ThimRender` object is passed to every callback, so an observer can associate its own timer with the operation.

Observer failures never change the rendered result, replace the original render failure or prevent other observers from running. When no observers are registered, `ThimRenderer` takes its existing fast path without allocating observation metadata.

Artifacts and the Gradle plugin marker are published to Maven Central. Add `mavenCentral()` to `pluginManagement` and dependency resolution.

## Template syntax

Thim accepts:

- `${property}` and null-safe property paths (not `Object` methods such as `toString`)
- `th:text` of String, number, Boolean, enum, UUID, or `java.time` values
- `th:each`
- `th:if` and `th:unless`
- `th:switch` over a non-null enum with a `th:case` on each direct child; together the cases must name every constant exactly once
- `<ui:icon-NAME/>` for each `templates/icons/NAME.svg`, and `<ui:icon th:props="${icon}"/>` for a generated `Icon` constant
- fixed, build-time `th:fragment` and `th:replace` composition
- typed `th:component` / `th:props` composition with `th:slot` and `th:fill`
- property, message, static URL and quoted-literal values on ordinary `th:*` attributes
- `no.beint.thim.TrustedUrl` properties on URL attributes such as `th:href`, `th:src` and `th:action` (not `javascript:` or blank values)
- conditional HTML boolean attributes
- literal `#{message(argument=${property})}` expressions with typed, named arguments
- `lang` on `<html>` from the request locale when the attribute is omitted

Every dynamic value is encoded for its output context. Use static `@{...}` expressions or `TrustedUrl` for URLs, and use `SafeHtml` only with `th:utext`. Dynamic JavaScript, CSS and event-handler content is rejected.

Missing models, properties, messages and routes; unsafe nullable access; malformed HTML; nested forms; duplicate fragments; and unsupported output contexts fail compilation. Prepare computed display values in the page model.

## Modules

- `runtime`: dependency-free Java output API
- `compiler`: build-time Java and Kotlin type analysis
- `spring`: Java Spring MVC adapter
- `gradle-plugin`: Java and Kotlin build integration
- `settings-plugin`: isolated build-wide validation without a Kotlin/KSP classpath
- `example`: Spring Boot application
- `benchmark`: generated-renderer fixtures, regression tests, and JMH benches

## Performance tests

The `benchmark` module renders compiled inbox, catalog, and mostly-static pages, plus the `HtmlOutput` hot paths. `./gradlew build` runs the JUnit suite: it checks output, measures median nanoseconds per render after warmup, and fails if a case is slower than the committed ceiling in `benchmark/src/test/resources/render-baselines.properties`. The ceilings leave about 50× slack, so only a real regression fails them on a busy runner. Comparisons between two timings, such as component against inline HTML or 1 against 50 catalog items, are too noisy on shared CI runners to assert on; run them with JMH.

Ceilings are intentionally loose so CI noise does not fail the build. Tighten them after a real improvement. Print the measured times with:

```shell
./gradlew :benchmark:test --info
```

For a longer local run that is better at guiding speed work:

```shell
./gradlew :benchmark:jmh
```

`TemplateCompilerBenchmark` measures parsing and fragment expansion separately from KSP and Java compilation.
Its default fixtures contain 100 and 1,000 fragment calls. To measure an application's existing templates:

```shell
./gradlew :benchmark:jmhJar
java -jar benchmark/build/libs/benchmark-0.19.1-jmh.jar TemplateCompilerBenchmark \
  -p templatesDirectory=/absolute/path/to/src/main/resources/templates -p elements=100 \
  -f 2 -prof gc
```

Sources are loaded before measurement. Parsing covers every HTML file; fragment expansion covers templates
without fragment declarations, since the benchmark does not resolve page models. `elements` controls only
the synthetic fixture. These measurements describe compiler phases, not total application build time.

See [DESIGN.md](DESIGN.md) for the architecture.
