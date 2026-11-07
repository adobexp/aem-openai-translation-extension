/*
 * Copyright 2026 AdobeXP
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.adobexp.aem.translation.openai.impl;

/** Shared identifiers for the OpenAI translation connector. */
public final class OpenAiTranslationConstants {

    /**
     * Value of the {@code translationFactory} service property and therefore the value AEM stores in
     * {@code sites_defaultTranslationProvider} / {@code assets_defaultTranslationProvider}.
     */
    public static final String FACTORY_NAME = "openai-translation";

    /**
     * Root of the context aware configuration collection AEM resolves for this provider.
     *
     * <p>{@code TranslationCloudConfigUtil} takes the last segment of this path and looks up the
     * {@code cloudconfigs/translation/<segment>} collection for every provider named in a Translation
     * Integration configuration. The collection must resolve to at least one child or the Prepare
     * Translation Project workflow step fails with a null dereference, so the ui.apps package ships an
     * inert child under this path. No credentials live there.</p>
     */
    public static final String CLOUD_CONFIG_ROOT_PATH =
            "/apps/settings/cloudconfigs/translation/" + FACTORY_NAME;

    private OpenAiTranslationConstants() {
        // constants only
    }
}
