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
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.apache.http.HttpEntity;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.entity.StringEntity;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.util.EntityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

/**
 * Thin wrapper over an OpenAI-compatible {@code /chat/completions} endpoint that turns a batch of
 * source strings into a batch of translated strings.
 */
class OpenAiChatClient {

    private static final Logger LOG = LoggerFactory.getLogger(OpenAiChatClient.class);

    private static final String ROLE = "role";
    private static final String CONTENT = "content";
    private static final long BASE_BACKOFF_MS = 1000L;
    private static final long MAX_BACKOFF_MS = 16000L;

    private final CloseableHttpClient httpClient;
    private final OpenAiTranslationSettings settings;
    private final Gson gson = new Gson();

    OpenAiChatClient(CloseableHttpClient httpClient, OpenAiTranslationSettings settings) {
        this.httpClient = httpClient;
        this.settings = settings;
    }

    /**
     * Sends one batch and returns exactly as many translations as there were sources.
     *
     * @throws OpenAiChatException when the endpoint fails or answers with a mismatched array
     */
    List<String> translateBatch(List<String> sources, String systemPrompt) throws OpenAiChatException {
        String userMessage = gson.toJson(sources);
        String payload = buildRequestBody(systemPrompt, userMessage);

        String content = callWithRetries(payload);
        List<String> translations = parseTranslations(content);

        if (translations.size() != sources.size()) {
            throw new OpenAiChatException("Model returned " + translations.size()
                    + " translations for " + sources.size() + " source strings");
        }
        return translations;
    }

    private String buildRequestBody(String systemPrompt, String userMessage) {
        JsonObject system = new JsonObject();
        system.addProperty(ROLE, "system");
        system.addProperty(CONTENT, systemPrompt);

        JsonObject user = new JsonObject();
        user.addProperty(ROLE, "user");
        user.addProperty(CONTENT, userMessage);

        JsonArray messages = new JsonArray();
        messages.add(system);
        messages.add(user);

        JsonObject body = new JsonObject();
        body.addProperty("model", settings.getModel());
        body.add("messages", messages);
        if (settings.isSendTemperature()) {
            body.addProperty("temperature", settings.getTemperature());
        }
        return gson.toJson(body);
    }

    private String callWithRetries(String payload) throws OpenAiChatException {
        OpenAiChatException lastFailure = null;

        for (int attempt = 0; attempt <= settings.getRetryAttempts(); attempt++) {
            if (attempt > 0) {
                sleepBeforeRetry(attempt);
            }
            try {
                return call(payload);
            } catch (RetryableFailure e) {
                lastFailure = new OpenAiChatException(e.getMessage(), e.getCause());
                LOG.warn("OpenAI translation request failed (attempt {} of {}): {}",
                        attempt + 1, settings.getRetryAttempts() + 1, e.getMessage());
            }
        }
        throw lastFailure != null ? lastFailure
                : new OpenAiChatException("OpenAI translation request failed without a reported cause");
    }

    private String call(String payload) throws RetryableFailure, OpenAiChatException {
        HttpPost post = new HttpPost(settings.getChatCompletionsUrl());
        post.setConfig(RequestConfig.custom()
                .setConnectTimeout(settings.getConnectTimeout())
                .setConnectionRequestTimeout(settings.getConnectTimeout())
                .setSocketTimeout(settings.getSocketTimeout())
                .build());
        post.setHeader("Authorization", "Bearer " + settings.getApiKey());
        post.setHeader("Content-Type", "application/json; charset=UTF-8");
        post.setHeader("Accept", "application/json");
        if (!settings.getHttpReferer().isEmpty()) {
            post.setHeader("HTTP-Referer", settings.getHttpReferer());
        }
        if (!settings.getAppTitle().isEmpty()) {
            post.setHeader("X-Title", settings.getAppTitle());
        }
        post.setEntity(new StringEntity(payload, StandardCharsets.UTF_8));

        try (CloseableHttpResponse response = httpClient.execute(post)) {
            int status = response.getStatusLine().getStatusCode();
            String body = readBody(response.getEntity());

            if (status == 429 || status >= 500) {
                throw new RetryableFailure("HTTP " + status + " from " + settings.getChatCompletionsUrl()
                        + ": " + abbreviate(body), null);
            }
            if (status < 200 || status >= 300) {
                throw new OpenAiChatException("HTTP " + status + " from " + settings.getChatCompletionsUrl()
                        + ": " + abbreviate(body));
            }
            return extractMessageContent(body);
        } catch (IOException e) {
            throw new RetryableFailure("Could not reach " + settings.getChatCompletionsUrl()
                    + ": " + e.getMessage(), e);
        }
    }

    private String readBody(HttpEntity entity) throws IOException {
        return entity == null ? "" : EntityUtils.toString(entity, StandardCharsets.UTF_8);
    }

    private String extractMessageContent(String body) throws OpenAiChatException {
        JsonObject root = parseObject(body);

        if (root.has("error") && root.get("error").isJsonObject()) {
            JsonObject error = root.getAsJsonObject("error");
            String message = error.has("message") ? error.get("message").getAsString() : error.toString();
            throw new OpenAiChatException("Endpoint reported an error: " + message);
        }

        JsonArray choices = root.has("choices") && root.get("choices").isJsonArray()
                ? root.getAsJsonArray("choices") : null;
        if (choices == null || choices.size() == 0) {
            throw new OpenAiChatException("Response contained no choices: " + abbreviate(body));
        }

        JsonObject message = choices.get(0).getAsJsonObject().getAsJsonObject("message");
        if (message == null || !message.has(CONTENT) || message.get(CONTENT).isJsonNull()) {
            throw new OpenAiChatException("Response contained no message content: " + abbreviate(body));
        }

        String content = message.get(CONTENT).getAsString();
        if (settings.isLogContent()) {
            LOG.debug("Model reply: {}", content);
        }
        return content;
    }

    private JsonObject parseObject(String body) throws OpenAiChatException {
        try {
            JsonElement parsed = JsonParser.parseString(body);
            if (!parsed.isJsonObject()) {
                throw new OpenAiChatException("Expected a JSON object but got: " + abbreviate(body));
            }
            return parsed.getAsJsonObject();
        } catch (JsonParseException e) {
            throw new OpenAiChatException("Could not parse the response as JSON: " + abbreviate(body), e);
        }
    }

    /**
     * Models occasionally wrap the array in a markdown fence or in a single-property object,
     * so unwrap both before giving up.
     */
    private List<String> parseTranslations(String content) throws OpenAiChatException {
        String cleaned = stripCodeFence(content).trim();

        JsonElement parsed;
        try {
            parsed = JsonParser.parseString(cleaned);
        } catch (JsonParseException e) {
            throw new OpenAiChatException("Model reply was not valid JSON: " + abbreviate(cleaned), e);
        }

        JsonArray array = asStringArray(parsed);
        if (array == null) {
            throw new OpenAiChatException("Model reply was not a JSON array of strings: " + abbreviate(cleaned));
        }

        List<String> translations = new ArrayList<>(array.size());
        for (JsonElement element : array) {
            translations.add(element.isJsonNull() ? "" : element.getAsString());
        }
        return translations;
    }

    private static JsonArray asStringArray(JsonElement parsed) {
        if (parsed.isJsonArray()) {
            return parsed.getAsJsonArray();
        }
        if (parsed.isJsonObject()) {
            for (String key : parsed.getAsJsonObject().keySet()) {
                JsonElement candidate = parsed.getAsJsonObject().get(key);
                if (candidate.isJsonArray()) {
                    return candidate.getAsJsonArray();
                }
            }
        }
        return null;
    }

    private static String stripCodeFence(String content) {
        String trimmed = content.trim();
        if (!trimmed.startsWith("```")) {
            return trimmed;
        }
        int firstNewline = trimmed.indexOf('\n');
        if (firstNewline < 0) {
            return trimmed;
        }
        String withoutOpening = trimmed.substring(firstNewline + 1);
        int closing = withoutOpening.lastIndexOf("```");
        return closing < 0 ? withoutOpening : withoutOpening.substring(0, closing);
    }

    private void sleepBeforeRetry(int attempt) {
        long delay = Math.min(MAX_BACKOFF_MS, BASE_BACKOFF_MS * (1L << (attempt - 1)));
        try {
            Thread.sleep(delay);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String abbreviate(String value) {
        if (value == null) {
            return "";
        }
        String single = value.replaceAll("\\s+", " ").trim();
        return single.length() <= 600 ? single : single.substring(0, 600) + "...";
    }

    /** Signals a condition worth retrying, such as a rate limit or a transport error. */
    private static final class RetryableFailure extends Exception {
        private static final long serialVersionUID = 1L;

        RetryableFailure(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
