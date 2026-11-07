# ui.vw.content

Volkswagen sample content package, used to exercise the OpenAI Translator connector against the OOTB
AEM translation framework.

English is the only authored language, and it is the only language root this package ships for Sites and
Experience Fragments. AEM's own **Create Language Copy** wizard creates the target roots.

## Structure

- `/content/vw/language-masters/en` — English language master (full site), the only site language root
- `/content/experience-fragments/vw/language-masters/en` — English header / footer XFs
- `/content/dam/vw/en` — English DAM language root holding the source Content Fragments under `cfm/models`
- `/content/dam/vw/{de,es,fr}` — pre-created empty DAM language roots (`cfm/models` folder only)
- `/content/dam/vw/global` — shared binaries (images), deliberately **not** a language root
- `/conf/vw` — site conf, MSM blueprint and the Translation Integration configuration

## Do not pre-create target language roots for Sites

Third party connectors such as Phrase want empty target roots to exist up front. AEM's OOTB Create
Language Copy wizard does the opposite: it **excludes** any language that already has a copy. Shipping an
empty `/content/vw/language-masters/de` makes `de` disappear from the wizard's target language list,
leaving only `de_at`, `de_ch`, `de_de` and `de_lu`.

So Sites and Experience Fragments ship English only. The DAM target roots are harmless because the Assets
copy is driven by the Sites job rather than by the Assets wizard.

## Why the DAM layout matters

AEM derives the locale of a DAM language copy from the **folder name**. A folder called `global` is not a
locale, so the OOTB language copy wizard will not treat it as a language root and Content Fragment
translation silently does nothing.

Translatable Content Fragments therefore live under `/content/dam/vw/en/cfm/models`, while binary images
stay under `/content/dam/vw/global` where every market shares them. `sites_translateEmbeddedAssets` is set
to `donottranslate` so those shared binaries are never copied per language.

## Translation Integration

`/conf/vw/settings/cloudconfigs/translation/translationcfg/openai-sites` selects the
`openai-translation` provider with `machineTranslation` for both Sites and Assets, and enables
`assets_contentFragmentAssets=translate`.

There is no connector cloud configuration: the endpoint, model, API key and system prompt all come from
the `AdobeXP - OpenAI Translator` OSGi configuration shipped by the parent project. Every language root
therefore carries a single `cq:cloudserviceconfigs` entry pointing at `openai-sites`.

## Build and deploy

```bash
mvn clean install -pl ui.vw.content -am -DskipTests -PautoInstallPackage
```

Filter roots use `mode="replace"`, so extra nodes under `/content/vw`, the XF root, `/content/dam/vw`
and `/conf/vw` are removed on install.

Requires AdobeXP (`adobexp-aem-quickstart.all`) with the product-detail and product-card-grid components,
plus the Car Model content fragment model under `/conf/vw`.
