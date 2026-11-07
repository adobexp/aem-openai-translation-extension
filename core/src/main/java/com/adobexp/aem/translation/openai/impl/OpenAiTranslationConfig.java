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

import org.osgi.service.metatype.annotations.AttributeDefinition;
import org.osgi.service.metatype.annotations.AttributeType;
import org.osgi.service.metatype.annotations.ObjectClassDefinition;

/**
 * Everything the OpenAI translation connector needs, so that no legacy translation
 * cloud service configuration has to exist in the repository.
 */
@ObjectClassDefinition(
        name = "AdobeXP - OpenAI Translator",
        description = "Registers an \"OpenAI Translator\" machine translation provider for AEM translation projects, "
                + "backed by any OpenAI-compatible /chat/completions endpoint such as OpenAI or OpenRouter.")
public @interface OpenAiTranslationConfig {

    @AttributeDefinition(
            name = "Service Label",
            description = "Label shown in the Translation Provider dropdown of the Translation Integration configuration.")
    String serviceLabel() default "OpenAI Translator";

    @AttributeDefinition(
            name = "Service Attribution",
            description = "Attribution text AEM shows next to machine translated content.")
    String serviceAttribution() default "Translated with OpenAI";

    @AttributeDefinition(
            name = "Base URL",
            description = "Root of the OpenAI-compatible API. \"/chat/completions\" is appended to it.")
    String baseUrl() default "https://openrouter.ai/api/v1";

    @AttributeDefinition(
            name = "Model",
            description = "Model identifier, for example openai/gpt-5.6-sol on OpenRouter or gpt-5.6 on api.openai.com.")
    String model() default "openai/gpt-5.6-sol";

    @AttributeDefinition(
            name = "API Key",
            description = "Bearer token sent in the Authorization header.",
            type = AttributeType.PASSWORD)
    String apiKey() default "";

    @AttributeDefinition(
            name = "System Prompt",
            description = "System message sent with every translation request. Supported placeholders: "
                    + "{sourceLanguage}, {targetLanguage}, {sourceLanguageName}, {targetLanguageName}, "
                    + "{contentType} and {category}.",
            type = AttributeType.STRING)
    String systemPrompt() default
            "You are a professional localisation specialist working on Adobe Experience Manager website content.\n"
            + "\n"
            + "Translate from {sourceLanguageName} ({sourceLanguage}) into {targetLanguageName} ({targetLanguage}).\n"
            + "\n"
            + "Localisation rules:\n"
            + "- Produce natural, idiomatic copy in the local dialect and register actually used for {targetLanguage}. "
            + "Never translate word for word.\n"
            + "- Respect the regional spelling, punctuation, quotation marks, capitalisation, number, currency and "
            + "date conventions of {targetLanguage}.\n"
            + "- Keep the tone of marketing website copy: concise, active and customer facing. Preserve the intent of "
            + "headlines and calls to action rather than their literal wording.\n"
            + "- Choose the level of formality that a native speaker would expect from a premium brand in that market.\n"
            + "\n"
            + "Technical rules:\n"
            + "- The content type of every string is {contentType}. For HTML, preserve every tag, attribute and entity "
            + "exactly, and translate only the visible text plus the alt and title attribute values.\n"
            + "- Leave untouched: placeholders such as ${...}, {0}, {{...}} and %s, URLs, repository paths beginning "
            + "with a slash, email addresses, file names and code fragments.\n"
            + "- Do not translate brand names, product names, model names or trim levels.\n"
            + "- Preserve leading and trailing whitespace exactly as in the source string.\n"
            + "- Do not add, remove, merge or reorder strings, and never add explanations, notes or markdown fences.\n"
            + "\n"
            + "The user message is a JSON array of source strings. Reply with only a JSON array of the translated "
            + "strings, in the same order and with exactly the same number of elements. If a string has nothing to "
            + "translate, repeat it verbatim.";

    @AttributeDefinition(
            name = "Locale Specific Guidance",
            description = "Extra guidance appended to the system prompt for a given target language, as "
                    + "<aem language code>=<instruction>. The most specific match wins, so de_at beats de. "
                    + "Example: de_de=Address the reader with the formal \"Sie\".")
    String[] localePrompts() default {};

    @AttributeDefinition(
            name = "Content Category Guidance",
            description = "Extra guidance appended to the system prompt for a given AEM content category, as "
                    + "<category>=<instruction>. Example: general=Prefer everyday vocabulary over jargon.")
    String[] categoryPrompts() default {};

    @AttributeDefinition(
            name = "Maximum Strings Per Request",
            description = "Upper bound on how many strings are translated in a single request.")
    int maxBatchSize() default 20;

    @AttributeDefinition(
            name = "Maximum Characters Per Request",
            description = "Upper bound on the total source characters batched into a single request. A single string "
                    + "longer than this limit is still sent on its own.")
    int maxBatchChars() default 12000;

    @AttributeDefinition(
            name = "Send Temperature",
            description = "Send the temperature parameter. Leave disabled for reasoning models that reject it.")
    boolean sendTemperature() default false;

    @AttributeDefinition(
            name = "Temperature",
            description = "Sampling temperature used when \"Send Temperature\" is enabled. Low values keep "
                    + "translations deterministic.")
    String temperature() default "0.2";

    @AttributeDefinition(
            name = "Connect Timeout (ms)",
            description = "Socket connect and connection request timeout.")
    int connectTimeout() default 15000;

    @AttributeDefinition(
            name = "Socket Timeout (ms)",
            description = "Read timeout. Reasoning models can take a while on large batches.")
    int socketTimeout() default 180000;

    @AttributeDefinition(
            name = "Retry Attempts",
            description = "Number of retries after a rate limit, server error or timeout, using exponential backoff.")
    int retryAttempts() default 3;

    @AttributeDefinition(
            name = "HTTP Referer Header",
            description = "Optional HTTP-Referer header. OpenRouter uses it to attribute traffic to an application.")
    String httpReferer() default "";

    @AttributeDefinition(
            name = "Application Title Header",
            description = "Optional X-Title header. OpenRouter shows it in the activity dashboard.")
    String appTitle() default "AEM OpenAI Translation Extension";

    @AttributeDefinition(
            name = "Log Translated Content",
            description = "Log source and translated strings at DEBUG level. Keep disabled outside local development.")
    boolean logContent() default false;
}
