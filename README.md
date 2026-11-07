# AEM OpenAI Translation Extension

Adds an **OpenAI Translator** machine translation provider to the out-of-the-box AEMaaCS translation
framework, so ordinary AEM Translation Projects can translate Sites pages, Experience Fragments and
Content Fragments through any OpenAI-compatible `/chat/completions` endpoint (OpenAI, OpenRouter, Azure
OpenAI compatible gateways, and so on).

Endpoint, model, API key and the translation system prompt all live in **OSGi configuration**. No legacy
translation cloud service has to be created or connected.

## Modules

| Module | Contents |
|--------|----------|
| `core` | OSGi bundle: the `TranslationServiceFactory`, the translation service and the chat client |
| `ui.apps` | The context aware configuration collection AEM requires for the provider (no credentials) |
| `ui.config` | The `AdobeXP - OpenAI Translator` OSGi configuration and a dedicated log file |
| `ui.apps.structure` | Repository structure package |
| `all` | Container package that installs the bundle plus the OSGi configuration |
| `sampleProjects/vw` | Standalone sample AEM site used to exercise the connector end to end |

## Build and install

The reactor targets the AEMaaCS SDK API that matches the local quickstart
(`2026.4.25520.20260417T163942Z-260400`) on Java 11.

```bash
# connector -> local author on localhost:4502 (admin/admin)
mvn clean install -PautoInstallSinglePackage -DskipTests
```

Then install the sample site, apps before content:

```bash
cd sampleProjects/vw
mvn clean install -DskipTests -PautoInstallPackage -pl ui.vw.apps.structure,ui.vw.apps
mvn clean install -DskipTests -PautoInstallPackage -pl ui.vw.content
```

The sample site renders with the AdobeXP components, so build and install
[adobexp](https://github.com/) (`adobexp-aem-quickstart`) first if it is not already on the instance:

```bash
cd /path/to/adobexp
mvn clean install -PautoInstallSinglePackage -DskipTests -Dgpg.skip=true
```

## Configuration

Before this project can translate, put a real API key in
`ui.config/src/main/content/jcr_root/apps/aem-openai-translation-extension/osgiconfig/config.author/com.adobexp.aem.translation.openai.impl.OpenAiTranslationServiceFactoryImpl.cfg.json`.
The committed `apiKey` value is the placeholder `REPLACE_WITH_YOUR_OPENROUTER_API_KEY`. Replace it with your
OpenRouter key (or the key for whichever OpenAI-compatible endpoint `baseUrl` points at), then install
`ui.config`. You can also set the key afterwards on the author in `/system/console/configMgr` under
**AdobeXP - OpenAI Translator**. Do not commit a real key.

Everything else is on that same OSGi configuration
(PID `com.adobexp.aem.translation.openai.impl.OpenAiTranslationServiceFactoryImpl`).

| Property | Default | Notes |
|----------|---------|-------|
| `baseUrl` | `https://openrouter.ai/api/v1` | `/chat/completions` is appended if absent |
| `model` | `openai/gpt-5.6-sol` | Any chat completion model |
| `apiKey` | `REPLACE_WITH_YOUR_OPENROUTER_API_KEY` | Placeholder in git. Replace it before use. Sent as `Authorization: Bearer` |
| `systemPrompt` | see below | Supports `{sourceLanguage}`, `{targetLanguage}`, `{sourceLanguageName}`, `{targetLanguageName}`, `{contentType}`, `{category}` |
| `localePrompts` | empty | `de=Address the reader with the formal "Sie".` Most specific match wins, so `de_at` beats `de` |
| `categoryPrompts` | empty | Same shape, keyed on the AEM content category |
| `maxBatchSize` / `maxBatchChars` | 20 / 12000 | Request sizing |
| `sendTemperature` / `temperature` | false / 0.2 | Leave disabled for reasoning models that reject the parameter |
| `connectTimeout` / `socketTimeout` | 15000 / 180000 | Milliseconds |
| `retryAttempts` | 3 | Exponential backoff on 429, 5xx and transport errors |
| `logContent` | false | Logs source and translated strings at DEBUG to `logs/openai-translation.log` |

The default system prompt asks for natural, dialect-correct marketing copy, preserves inline HTML,
placeholders, URLs and brand names, and requires the reply to be a JSON array of exactly the same length
and order as the input.

## How it hooks into AEM

```mermaid
flowchart TD
  Proj["Translation Project job"] --> TM["TranslationManager.createTranslationService(resource)"]
  TM --> MTC["Translation Integration config<br/>sites_defaultTranslationProvider = openai-translation"]
  MTC --> Reg["TranslationConnectors registry<br/>keyed by the translationFactory service property"]
  Reg --> Fac["OpenAiTranslationServiceFactoryImpl"]
  Fac --> Cfg["OSGi config: baseUrl, model, apiKey, systemPrompt"]
  Fac --> Svc["OpenAiTranslationServiceImpl.translateArray"]
  Svc --> OR["POST {baseUrl}/chat/completions"]
```

AEM resolves a provider by the string in `sites_defaultTranslationProvider` /
`assets_defaultTranslationProvider` and looks it up in a registry keyed by the `translationFactory` OSGi
service property, which is `openai-translation` here. The connector supports `MACHINE_TRANSLATION` only;
the human translation job methods report `SERVICE_NOT_IMPLEMENTED`, exactly as Adobe's bundled Microsoft
connector does.

### Why ui.apps still ships a cloud configuration node

`getServiceCloudConfigClass()` returns `null`, which makes
`TranslationCloudConfigUtil.getCloudConfigPathAppliedOnResource` return early instead of hunting for a
connector configuration. That covers the translation path itself, but two other pieces of AEM still expect
a configuration collection to exist for any provider named in a Translation Integration configuration.

**1. The Prepare Translation Project workflow.** For any resource carrying `cq:conf`, it calls
`getCAConfigs`, which iterates every named provider, reads `getServiceCloudConfigRootPath()`, takes its
last path segment and resolves the `cloudconfigs/translation/<segment>` context aware configuration
collection. If that collection has no child, AEM dereferences `null` and the workflow step fails with:

```
java.lang.NullPointerException: Cannot invoke "Resource.getPath()" because "cc" is null
  at TranslationCloudConfigUtilImpl.addConfigFromProvider
```

**2. The Translation Project "Advanced" tab.** Its clientlib calls
`/libs/cq/gui/components/projects/admin/translation?operation=cloudConfigList&rootPath=<provider root>`
and then, in `updateTranslationProviderSelection`, **clears the provider dropdown and re-adds only those
providers whose `cloudConfigList` came back non-empty**. A provider with no configuration is dropped and
the dropdown renders blank even though the project stores the provider correctly.

`TranslationSupportServlet` builds that list by adapting each child of the collection to
`com.day.cq.wcm.webservicesupport.Configuration`, which only works for a `cq:Page` carrying
`cq:cloudservicename`. A plain `sling:Folder` satisfies requirement 1 but not requirement 2.

So `ui.apps` ships `/apps/settings/cloudconfigs/translation/openai-translation/default` as a real
configuration page, mirroring how AEM itself ships
`/libs/settings/cloudconfigs/translation/msft-translation/msft_trial`. It carries a title, a description
and `cq:cloudservicename` — no credentials. The filter uses `mode="replace"` so the node type is corrected
on upgrade; FileVault's default merge mode will not change an existing node's primary type.

`/apps` works because Sling's `DefaultConfigurationResourceResolvingStrategy` on AEM is configured with
`fallbackPaths = ["/conf/global", "/apps", "/libs"]`.

### Trade-off

Because there is no editable cloud service, **OpenAI Translator does not appear as a configurable tile
under Tools > Cloud Services > Translation Cloud Services**. It does appear, correctly labelled, in:

- the Translation Provider dropdown of the Translation Integration configuration,
- the Create Language Copy wizard, and
- the Translation Provider and Translation Provider Credential fields on a translation project's
  **Advanced** tab.

## Content requirements learned the hard way

The sample site encodes three requirements that are easy to get wrong. All three produce silent or
confusing failures rather than obvious errors.

1. **Do not set `jcr:language` together with `cq:isLanguageRoot` on a language root.**
   `TranslationUtils.getLanguageRootLocale` trusts `jcr:content/jcr:language` whenever
   `cq:isLanguageRoot` is true, and Create Language Copy copies both properties verbatim. A `de` copy then
   still reports English, the translation project is created with source and target both `en`, and nothing
   is ever translated. Let AEM derive the locale from the path segment instead.

2. **Do not pre-create empty target language roots for Sites or Experience Fragments.**
   Third party connectors such as Phrase want them; AEM's own wizard *excludes* any language that already
   has a copy, so an empty `/content/vw/language-masters/de` removes `de` from the target list and leaves
   only `de_at`, `de_ch`, `de_de` and `de_lu`.

3. **Pages need `cq:lastModified`.**
   Content installed from a package often has none. AEM's reference crawl
   (`TranslationLanguageCopy.isSrcModifiedAfterDestTranslationLastUpdate`) dereferences it without a null
   check, so Experience Fragment translation fails with
   `Cannot invoke "Calendar.getTimeInMillis()" because "srcLastModified" is null`.

A fourth point is about DAM layout rather than a bug: AEM derives the locale of a DAM language copy from
the **folder name**, so translatable Content Fragments must sit under a locale-named folder
(`/content/dam/vw/en/cfm/...`). Shared binaries stay in a non-locale folder (`/content/dam/vw/global`) so
AEM never tries to language-copy them.

Custom components also need `assetNode` entries in `translation_rules.xml` for their reference properties,
otherwise a DE page keeps pointing at the EN Content Fragments. See
`sampleProjects/vw/ui.vw.apps/src/main/content/jcr_root/apps/settings/translation/rules/translation_rules.xml`.

## Verifying an installation

```bash
# the factory is registered next to Adobe's Microsoft connector
curl -s -u admin:admin http://localhost:4502/system/console/services.json \
  | python3 -c "import json,sys;[print(s['bundleSymbolicName']) for s in json.load(sys.stdin)['data'] if 'TranslationServiceFactory' in ' '.join(s.get('types') or [])]"

# the provider is offered for machine translation
curl -s -u admin:admin \
  'http://localhost:4502/conf/vw/settings/cloudconfigs/translation/translationcfg/openai-sites/jcr:content.html' \
  | grep -o 'installedFactories = {[^}]*}'
# installedFactories = {"openai-translation":"OpenAI Translator","microsoft":"Microsoft"}
```

Then run **Sites > select the English language master > Create > Language Copy**, choose the target
language, Machine Translation and `openai-translation`, and pick *Create Translation Project(s)*.
Repeat for `/content/experience-fragments/<site>/language-masters/en`, which AEM treats as a separate
tree. With `logContent` enabled, `logs/openai-translation.log` shows every batch and translation.
