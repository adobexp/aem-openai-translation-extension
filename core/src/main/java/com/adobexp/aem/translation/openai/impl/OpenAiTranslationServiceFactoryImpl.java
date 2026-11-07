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

import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.osgi.services.HttpClientBuilderFactory;
import org.apache.sling.api.resource.Resource;
import org.osgi.service.component.ComponentContext;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.metatype.annotations.Designate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.adobe.granite.translation.api.TranslationConfig;
import com.adobe.granite.translation.api.TranslationConstants.TranslationMethod;
import com.adobe.granite.translation.api.TranslationException;
import com.adobe.granite.translation.api.TranslationService;
import com.adobe.granite.translation.api.TranslationServiceFactory;
import com.adobe.granite.translation.core.common.AbstractTranslationServiceFactory;

/**
 * Registers the "OpenAI Translator" provider with the AEM translation framework.
 *
 * <p>The framework resolves providers by the {@code translationFactory} service property, then hands the
 * factory a cloud configuration path taken from the legacy translation cloud service. This connector takes
 * its endpoint, model, key and prompt from OSGi configuration instead, so that path and the request
 * resource are ignored. {@link #getServiceCloudConfigClass()} therefore returns {@code null}, which makes
 * {@code TranslationCloudConfigUtil} short circuit rather than search for a configuration that will
 * never exist.</p>
 */
@Component(
        service = TranslationServiceFactory.class,
        immediate = true,
        property = {
                TranslationServiceFactory.PROPERTY_TRANSLATION_FACTORY + "="
                        + OpenAiTranslationConstants.FACTORY_NAME,
                "service.description=Factory for the AdobeXP OpenAI machine translation service",
                "service.vendor=AdobeXP"
        })
@Designate(ocd = OpenAiTranslationConfig.class)
public class OpenAiTranslationServiceFactoryImpl extends AbstractTranslationServiceFactory {

    private static final Logger LOG = LoggerFactory.getLogger(OpenAiTranslationServiceFactoryImpl.class);

    @Reference
    private TranslationConfig translationConfig;

    @Reference
    private HttpClientBuilderFactory httpClientBuilderFactory;

    private OpenAiTranslationSettings settings;
    private CloseableHttpClient httpClient;
    private OpenAiTranslationServiceImpl translationService;

    @Activate
    protected void activateFactory(ComponentContext componentContext, OpenAiTranslationConfig config) {
        // Lets AbstractTranslationServiceFactory pick up the translationFactory service property.
        super.activate(componentContext);

        this.settings = new OpenAiTranslationSettings(config);
        this.httpClient = httpClientBuilderFactory.newBuilder().build();
        this.translationService = new OpenAiTranslationServiceImpl(
                readSupportedLanguages(),
                Collections.emptyMap(),
                getServiceFactoryName(),
                TranslationMethod.MACHINE_TRANSLATION,
                translationConfig,
                settings,
                new OpenAiChatClient(httpClient, settings));

        LOG.info("OpenAI Translator registered as \"{}\" using model {} at {}{}",
                getServiceFactoryName(), settings.getModel(), settings.getChatCompletionsUrl(),
                settings.isUsable() ? "" : " (no API key configured yet, translation will fail)");
    }

    @Deactivate
    protected void deactivate() {
        translationService = null;
        if (httpClient != null) {
            try {
                httpClient.close();
            } catch (IOException e) {
                LOG.warn("Could not close the OpenAI HTTP client", e);
            }
            httpClient = null;
        }
    }

    @Override
    public TranslationService createTranslationService(TranslationMethod translationMethod, String cloudConfigPath)
            throws TranslationException {
        return createTranslationService(translationMethod, cloudConfigPath, null);
    }

    /**
     * The cloud configuration path and resource are deliberately unused. AEM calls this with nulls when it
     * populates the Translation Provider dropdown, so it must succeed without any repository configuration.
     */
    @Override
    public TranslationService createTranslationService(TranslationMethod translationMethod, String cloudConfigPath,
                                                      Resource resource) throws TranslationException {
        if (translationService == null) {
            throw new TranslationException("The OpenAI Translator is not active", 
                    TranslationException.ErrorCode.NO_ENGINE);
        }
        return translationService;
    }

    @Override
    public List<TranslationMethod> getSupportedTranslationMethods() {
        return Collections.singletonList(TranslationMethod.MACHINE_TRANSLATION);
    }

    /**
     * Returning null keeps {@code TranslationCloudConfigUtil.getCloudConfigPathAppliedOnResource} from
     * walking the context aware configuration tree for a connector configuration this project does not ship.
     */
    @Override
    public Class<?> getServiceCloudConfigClass() {
        return null;
    }

    /**
     * Advertises every language AEM knows about, since a large language model is not restricted to a
     * fixed provider language list. Falls back to English only if AEM cannot supply the list.
     */
    private Map<String, String> readSupportedLanguages() {
        try {
            Map<String, String> languages = translationConfig.getLanguages();
            if (languages != null && !languages.isEmpty()) {
                return Collections.unmodifiableMap(new LinkedHashMap<>(languages));
            }
            LOG.warn("AEM returned an empty language list, the OpenAI Translator will only advertise English");
        } catch (TranslationException e) {
            LOG.warn("Could not read the AEM language list, the OpenAI Translator will only advertise English", e);
        }
        return Collections.singletonMap("en", "English");
    }
}
