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

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Validated snapshot of {@link OpenAiTranslationConfig}, so the rest of the connector never has to
 * re-parse or re-validate OSGi values.
 */
final class OpenAiTranslationSettings {

    private static final String CHAT_COMPLETIONS_PATH = "/chat/completions";

    private final String serviceLabel;
    private final String serviceAttribution;
    private final String chatCompletionsUrl;
    private final String model;
    private final String apiKey;
    private final String systemPrompt;
    private final Map<String, String> localePrompts;
    private final Map<String, String> categoryPrompts;
    private final int maxBatchSize;
    private final int maxBatchChars;
    private final boolean sendTemperature;
    private final double temperature;
    private final int connectTimeout;
    private final int socketTimeout;
    private final int retryAttempts;
    private final String httpReferer;
    private final String appTitle;
    private final boolean logContent;

    OpenAiTranslationSettings(OpenAiTranslationConfig config) {
        this.serviceLabel = orDefault(config.serviceLabel(), "OpenAI Translator");
        this.serviceAttribution = orDefault(config.serviceAttribution(), "Translated with OpenAI");
        this.chatCompletionsUrl = toChatCompletionsUrl(config.baseUrl());
        this.model = orDefault(config.model(), "openai/gpt-5.6-sol");
        this.apiKey = config.apiKey() == null ? "" : config.apiKey().trim();
        this.systemPrompt = orDefault(config.systemPrompt(), "");
        this.localePrompts = toMap(config.localePrompts());
        this.categoryPrompts = toMap(config.categoryPrompts());
        this.maxBatchSize = Math.max(1, config.maxBatchSize());
        this.maxBatchChars = Math.max(500, config.maxBatchChars());
        this.sendTemperature = config.sendTemperature();
        this.temperature = toDouble(config.temperature(), 0.2d);
        this.connectTimeout = Math.max(1000, config.connectTimeout());
        this.socketTimeout = Math.max(1000, config.socketTimeout());
        this.retryAttempts = Math.max(0, config.retryAttempts());
        this.httpReferer = orDefault(config.httpReferer(), "");
        this.appTitle = orDefault(config.appTitle(), "");
        this.logContent = config.logContent();
    }

    /**
     * Accepts a base URL with or without the endpoint suffix, so operators can paste either
     * "https://openrouter.ai/api/v1" or the full completions URL.
     */
    private static String toChatCompletionsUrl(String baseUrl) {
        String base = orDefault(baseUrl, "https://openrouter.ai/api/v1").trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        if (base.endsWith(CHAT_COMPLETIONS_PATH)) {
            return base;
        }
        return base + CHAT_COMPLETIONS_PATH;
    }

    private static Map<String, String> toMap(String[] entries) {
        if (entries == null || entries.length == 0) {
            return Collections.emptyMap();
        }
        Map<String, String> parsed = new LinkedHashMap<>();
        for (String entry : entries) {
            if (entry == null) {
                continue;
            }
            int separator = entry.indexOf('=');
            if (separator <= 0 || separator == entry.length() - 1) {
                continue;
            }
            String key = entry.substring(0, separator).trim().toLowerCase();
            String value = entry.substring(separator + 1).trim();
            if (!key.isEmpty() && !value.isEmpty()) {
                parsed.put(key, value);
            }
        }
        return Collections.unmodifiableMap(parsed);
    }

    private static double toDouble(String value, double fallback) {
        if (value == null || value.trim().isEmpty()) {
            return fallback;
        }
        try {
            return Double.parseDouble(value.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static String orDefault(String value, String fallback) {
        return value == null || value.trim().isEmpty() ? fallback : value;
    }

    boolean isUsable() {
        return !apiKey.isEmpty() && !model.isEmpty();
    }

    String getServiceLabel() {
        return serviceLabel;
    }

    String getServiceAttribution() {
        return serviceAttribution;
    }

    String getChatCompletionsUrl() {
        return chatCompletionsUrl;
    }

    String getModel() {
        return model;
    }

    String getApiKey() {
        return apiKey;
    }

    String getSystemPrompt() {
        return systemPrompt;
    }

    Map<String, String> getLocalePrompts() {
        return localePrompts;
    }

    Map<String, String> getCategoryPrompts() {
        return categoryPrompts;
    }

    int getMaxBatchSize() {
        return maxBatchSize;
    }

    int getMaxBatchChars() {
        return maxBatchChars;
    }

    boolean isSendTemperature() {
        return sendTemperature;
    }

    double getTemperature() {
        return temperature;
    }

    int getConnectTimeout() {
        return connectTimeout;
    }

    int getSocketTimeout() {
        return socketTimeout;
    }

    int getRetryAttempts() {
        return retryAttempts;
    }

    String getHttpReferer() {
        return httpReferer;
    }

    String getAppTitle() {
        return appTitle;
    }

    boolean isLogContent() {
        return logContent;
    }
}
