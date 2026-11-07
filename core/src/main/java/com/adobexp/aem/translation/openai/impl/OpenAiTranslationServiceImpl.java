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

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.adobe.granite.comments.Comment;
import com.adobe.granite.comments.CommentCollection;
import com.adobe.granite.translation.api.TranslationConfig;
import com.adobe.granite.translation.api.TranslationConstants.ContentType;
import com.adobe.granite.translation.api.TranslationConstants.TranslationMethod;
import com.adobe.granite.translation.api.TranslationConstants.TranslationStatus;
import com.adobe.granite.translation.api.TranslationException;
import com.adobe.granite.translation.api.TranslationException.ErrorCode;
import com.adobe.granite.translation.api.TranslationMetadata;
import com.adobe.granite.translation.api.TranslationObject;
import com.adobe.granite.translation.api.TranslationResult;
import com.adobe.granite.translation.api.TranslationScope;
import com.adobe.granite.translation.api.TranslationState;
import com.adobe.granite.translation.core.common.AbstractTranslationService;
import com.adobe.granite.translation.core.common.TranslationResultImpl;

/**
 * Machine translation service backed by an OpenAI-compatible chat completions endpoint.
 *
 * <p>Only the machine translation half of {@link com.adobe.granite.translation.api.TranslationService}
 * is meaningful here. The human translation job methods behave like the bundled Microsoft connector
 * and report {@link ErrorCode#SERVICE_NOT_IMPLEMENTED}.</p>
 */
public class OpenAiTranslationServiceImpl extends AbstractTranslationService {

    private static final Logger LOG = LoggerFactory.getLogger(OpenAiTranslationServiceImpl.class);

    private static final String NOT_IMPLEMENTED = "Not supported by the OpenAI Translator, "
            + "which only provides machine translation";

    private final OpenAiTranslationSettings settings;
    private final OpenAiChatClient client;
    private final SystemPromptBuilder promptBuilder;
    private final Map<String, String> languageLabels;

    OpenAiTranslationServiceImpl(Map<String, String> availableLanguageMap,
                                Map<String, String> availableCategoryMap,
                                String serviceName,
                                TranslationMethod translationMethod,
                                TranslationConfig translationConfig,
                                OpenAiTranslationSettings settings,
                                OpenAiChatClient client) {

        super(availableLanguageMap, availableCategoryMap, serviceName, settings.getServiceLabel(),
                settings.getServiceAttribution(), OpenAiTranslationConstants.CLOUD_CONFIG_ROOT_PATH,
                translationMethod, translationConfig);

        this.settings = settings;
        this.client = client;
        this.promptBuilder = new SystemPromptBuilder(settings);
        this.languageLabels = availableLanguageMap == null ? Collections.emptyMap() : availableLanguageMap;
    }

    @Override
    public Map<String, String> supportedLanguages() {
        return languageLabels;
    }

    @Override
    public boolean isDirectionSupported(String sourceLanguage, String targetLanguage) throws TranslationException {
        return isKnownLanguage(sourceLanguage) && isKnownLanguage(targetLanguage);
    }

    @Override
    public String detectLanguage(String source, ContentType contentType) throws TranslationException {
        if (source == null || source.trim().isEmpty()) {
            throw new TranslationException("Cannot detect the language of an empty string",
                    ErrorCode.DETECTION_FAILURE);
        }
        requireCredentials();

        String prompt = "You identify the language of website content. Reply with only a JSON array holding a single "
                + "element: the AEM language code of the text, lower case, using an underscore between language and "
                + "region when the region is certain, for example [\"de_de\"] or [\"fr\"]. Never explain.";
        try {
            List<String> detected = client.translateBatch(Collections.singletonList(source), prompt);
            String code = LanguageCodes.normalise(detected.get(0));
            if (code.isEmpty()) {
                throw new TranslationException("Language detection returned an empty code",
                        ErrorCode.DETECTION_FAILURE);
            }
            return code;
        } catch (OpenAiChatException e) {
            throw new TranslationException("Language detection failed: " + e.getMessage(), e,
                    ErrorCode.DETECTION_FAILURE);
        }
    }

    @Override
    public TranslationResult translateString(String source, String sourceLanguage, String targetLanguage,
                                             ContentType contentType, String contentCategory)
            throws TranslationException {

        TranslationResult[] results = translateArray(new String[] { source }, sourceLanguage, targetLanguage,
                contentType, contentCategory);
        return results.length > 0 ? results[0] : null;
    }

    @Override
    public TranslationResult[] translateArray(String[] sources, String sourceLanguage, String targetLanguage,
                                              ContentType contentType, String contentCategory)
            throws TranslationException {

        if (sources == null || sources.length == 0) {
            return new TranslationResult[0];
        }

        String[] translations = new String[sources.length];
        List<Integer> pending = new ArrayList<>();
        boolean identityTranslation = LanguageCodes.sameLanguage(sourceLanguage, targetLanguage);

        for (int i = 0; i < sources.length; i++) {
            if (identityTranslation || !isTranslatable(sources[i])) {
                translations[i] = sources[i];
            } else {
                pending.add(i);
            }
        }

        if (!pending.isEmpty()) {
            requireCredentials();
            String systemPrompt = promptBuilder.build(sourceLanguage, targetLanguage,
                    languageLabels.get(sourceLanguage), languageLabels.get(targetLanguage),
                    contentType, contentCategory);

            int failures = translatePending(pending, sources, translations, systemPrompt);
            if (failures == pending.size()) {
                throw new TranslationException("The OpenAI Translator could not translate any of the "
                        + pending.size() + " strings from " + sourceLanguage + " to " + targetLanguage,
                        ErrorCode.TRANSLATION_FAILED);
            }
            if (failures > 0) {
                LOG.error("The OpenAI Translator kept the source text for {} of {} strings while translating "
                        + "{} to {}. See the warnings above for the individual failures.",
                        failures, pending.size(), sourceLanguage, targetLanguage);
            }
        }

        TranslationResult[] results = new TranslationResult[sources.length];
        for (int i = 0; i < sources.length; i++) {
            results[i] = new TranslationResultImpl(translations[i], sourceLanguage, targetLanguage, contentType,
                    contentCategory, sources[i], TranslationResultImpl.UNKNOWN_RATING, null);
        }
        return results;
    }

    /**
     * Translates every pending index, batching to keep request sizes sane. A failed batch is retried
     * string by string so one unusable reply cannot cost a whole page.
     *
     * @return how many strings ended up keeping their source text
     */
    private int translatePending(List<Integer> pending, String[] sources, String[] translations,
                                 String systemPrompt) {
        int failures = 0;
        for (List<Integer> batch : batch(pending, sources)) {
            try {
                applyBatch(batch, sources, translations, systemPrompt);
            } catch (OpenAiChatException e) {
                if (batch.size() == 1) {
                    LOG.warn("Keeping the source text for one string: {}", e.getMessage());
                    translations[batch.get(0)] = sources[batch.get(0)];
                    failures++;
                    continue;
                }
                LOG.warn("Batch of {} strings failed ({}), retrying them individually", batch.size(), e.getMessage());
                failures += retryIndividually(batch, sources, translations, systemPrompt);
            }
        }
        return failures;
    }

    private int retryIndividually(List<Integer> batch, String[] sources, String[] translations,
                                  String systemPrompt) {
        int failures = 0;
        for (Integer index : batch) {
            try {
                applyBatch(Collections.singletonList(index), sources, translations, systemPrompt);
            } catch (OpenAiChatException e) {
                LOG.warn("Keeping the source text for one string: {}", e.getMessage());
                translations[index] = sources[index];
                failures++;
            }
        }
        return failures;
    }

    private void applyBatch(List<Integer> batch, String[] sources, String[] translations, String systemPrompt)
            throws OpenAiChatException {

        List<String> batchSources = new ArrayList<>(batch.size());
        for (Integer index : batch) {
            batchSources.add(sources[index]);
        }

        List<String> batchTranslations = client.translateBatch(batchSources, systemPrompt);

        for (int i = 0; i < batch.size(); i++) {
            int index = batch.get(i);
            String translated = batchTranslations.get(i);
            translations[index] = translated == null || translated.isEmpty() ? sources[index] : translated;
            if (settings.isLogContent()) {
                LOG.debug("Translated [{}] to [{}]", sources[index], translations[index]);
            }
        }
    }

    /**
     * Groups indexes into request sized chunks, bounded both by the string count and the total
     * character count. A single oversized string still travels on its own.
     */
    private List<List<Integer>> batch(List<Integer> pending, String[] sources) {
        List<List<Integer>> batches = new ArrayList<>();
        List<Integer> current = new ArrayList<>();
        int currentChars = 0;

        for (Integer index : pending) {
            int length = sources[index].length();
            boolean tooManyStrings = current.size() >= settings.getMaxBatchSize();
            boolean tooManyChars = !current.isEmpty() && currentChars + length > settings.getMaxBatchChars();

            if (tooManyStrings || tooManyChars) {
                batches.add(current);
                current = new ArrayList<>();
                currentChars = 0;
            }
            current.add(index);
            currentChars += length;
        }
        if (!current.isEmpty()) {
            batches.add(current);
        }
        return batches;
    }

    /**
     * Skips strings that hold no letters at all, such as numbers, punctuation or bare paths,
     * so they are never altered and never cost a request.
     */
    private static boolean isTranslatable(String source) {
        if (source == null || source.trim().isEmpty()) {
            return false;
        }
        for (int i = 0; i < source.length(); i++) {
            if (Character.isLetter(source.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    /**
     * AEM normally hands over codes from its own language list, but a hand edited
     * {@code jcr:language} should not abort a job - the model copes with any sane code.
     */
    private boolean isKnownLanguage(String languageCode) {
        if (languageCode == null || languageCode.trim().isEmpty()) {
            return false;
        }
        try {
            return validateLanguageCode(languageCode);
        } catch (TranslationException e) {
            LOG.warn("Language code {} is not in the AEM language list, translating anyway", languageCode);
            return true;
        }
    }

    private void requireCredentials() throws TranslationException {
        if (!settings.isUsable()) {
            throw new TranslationException("The OpenAI Translator has no API key or model configured. "
                    + "Set them on the \"AdobeXP - OpenAI Translator\" OSGi configuration.",
                    ErrorCode.MISSING_CREDENTIALS);
        }
    }

    // --- Human translation job API: intentionally unsupported, as with the bundled Microsoft connector ---

    @Override
    public TranslationResult[] getAllStoredTranslations(String source, String sourceLanguage, String targetLanguage,
                                                       ContentType contentType, String contentCategory,
                                                       String userId, int rating) throws TranslationException {
        throw notImplemented();
    }

    @Override
    public void storeTranslation(String source, String sourceLanguage, String targetLanguage, String translation,
                                 ContentType contentType, String contentCategory, String userId, int rating,
                                 String jobId) throws TranslationException {
        throw notImplemented();
    }

    @Override
    public void storeTranslation(String[] sources, String sourceLanguage, String targetLanguage,
                                 String[] translations, ContentType contentType, String contentCategory,
                                 String userId, int rating, String jobId) throws TranslationException {
        throw notImplemented();
    }

    @Override
    public String createTranslationJob(String name, String description, String sourceLanguage,
                                       String targetLanguage, Date dueDate, TranslationState state,
                                       TranslationMetadata metadata) throws TranslationException {
        throw notImplemented();
    }

    @Override
    public void updateTranslationJobMetadata(String jobId, TranslationMetadata metadata,
                                             TranslationMethod translationMethod) throws TranslationException {
        throw notImplemented();
    }

    @Override
    public String uploadTranslationObject(String jobId, TranslationObject translationObject)
            throws TranslationException {
        throw notImplemented();
    }

    @Override
    public TranslationScope getFinalScope(String jobId) throws TranslationException {
        throw notImplemented();
    }

    @Override
    public TranslationStatus updateTranslationJobState(String jobId, TranslationState state)
            throws TranslationException {
        throw notImplemented();
    }

    @Override
    public TranslationStatus getTranslationJobStatus(String jobId) throws TranslationException {
        throw notImplemented();
    }

    @Override
    public CommentCollection<Comment> getTranslationJobCommentCollection(String jobId) throws TranslationException {
        throw notImplemented();
    }

    @Override
    public void addTranslationJobComment(String jobId, Comment comment) throws TranslationException {
        throw notImplemented();
    }

    @Override
    public InputStream getTranslatedObject(String jobId, TranslationObject translationObject)
            throws TranslationException {
        throw notImplemented();
    }

    @Override
    public TranslationStatus updateTranslationObjectState(String jobId, TranslationObject translationObject,
                                                          TranslationState state) throws TranslationException {
        throw notImplemented();
    }

    @Override
    public TranslationStatus getTranslationObjectStatus(String jobId, TranslationObject translationObject)
            throws TranslationException {
        throw notImplemented();
    }

    @Override
    public TranslationStatus[] updateTranslationObjectsState(String jobId, TranslationObject[] translationObjects,
                                                             TranslationState[] states) throws TranslationException {
        throw notImplemented();
    }

    @Override
    public TranslationStatus[] getTranslationObjectsStatus(String jobId, TranslationObject[] translationObjects)
            throws TranslationException {
        throw notImplemented();
    }

    @Override
    public CommentCollection<Comment> getTranslationObjectCommentCollection(String jobId,
                                                                           TranslationObject translationObject)
            throws TranslationException {
        throw notImplemented();
    }

    @Override
    public void addTranslationObjectComment(String jobId, TranslationObject translationObject, Comment comment)
            throws TranslationException {
        throw notImplemented();
    }

    private static TranslationException notImplemented() {
        return new TranslationException(NOT_IMPLEMENTED, ErrorCode.SERVICE_NOT_IMPLEMENTED);
    }
}
