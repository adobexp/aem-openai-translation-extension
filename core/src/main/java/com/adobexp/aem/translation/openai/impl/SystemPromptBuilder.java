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

import java.util.Map;

import com.adobe.granite.translation.api.TranslationConstants.ContentType;

/**
 * Expands the configured system prompt for one translation direction and appends any
 * locale or category specific guidance.
 */
final class SystemPromptBuilder {

    private final OpenAiTranslationSettings settings;

    SystemPromptBuilder(OpenAiTranslationSettings settings) {
        this.settings = settings;
    }

    String build(String sourceLanguage, String targetLanguage, String sourceLabel, String targetLabel,
                 ContentType contentType, String category) {

        String prompt = settings.getSystemPrompt()
                .replace("{sourceLanguage}", nullToEmpty(sourceLanguage))
                .replace("{targetLanguage}", nullToEmpty(targetLanguage))
                .replace("{sourceLanguageName}", LanguageCodes.displayName(sourceLanguage, sourceLabel))
                .replace("{targetLanguageName}", LanguageCodes.displayName(targetLanguage, targetLabel))
                .replace("{contentType}", contentType == ContentType.HTML ? "HTML" : "plain text")
                .replace("{category}", nullToEmpty(category));

        StringBuilder builder = new StringBuilder(prompt);

        String localeGuidance = lookup(settings.getLocalePrompts(), targetLanguage);
        if (localeGuidance != null) {
            builder.append("\n\nGuidance for ").append(targetLanguage).append(":\n").append(localeGuidance);
        }

        String categoryGuidance = category == null ? null
                : settings.getCategoryPrompts().get(category.trim().toLowerCase());
        if (categoryGuidance != null) {
            builder.append("\n\nGuidance for the \"").append(category).append("\" content category:\n")
                    .append(categoryGuidance);
        }

        return builder.toString();
    }

    /**
     * Prefers an exact locale match such as {@code de_at} before the bare language {@code de}.
     */
    private static String lookup(Map<String, String> guidance, String languageCode) {
        if (guidance.isEmpty()) {
            return null;
        }
        String exact = guidance.get(LanguageCodes.normalise(languageCode));
        if (exact != null) {
            return exact;
        }
        return guidance.get(LanguageCodes.languageOnly(languageCode));
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
