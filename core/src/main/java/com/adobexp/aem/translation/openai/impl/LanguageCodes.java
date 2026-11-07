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

import java.util.Locale;

/**
 * Translates between AEM language codes ({@code de}, {@code de_de}, {@code zh_tw}) and the
 * human readable locale names that give the model enough context to pick the right dialect.
 */
final class LanguageCodes {

    private LanguageCodes() {
        // utility
    }

    /**
     * Converts an AEM language code into a {@link Locale}, tolerating the underscore separated
     * form AEM stores as well as BCP-47 hyphens.
     */
    static Locale toLocale(String aemLanguageCode) {
        if (aemLanguageCode == null || aemLanguageCode.trim().isEmpty()) {
            return null;
        }
        String[] parts = aemLanguageCode.trim().replace('-', '_').split("_");
        String language = parts[0].toLowerCase(Locale.ROOT);
        if (language.isEmpty()) {
            return null;
        }
        if (parts.length == 1) {
            return new Locale(language);
        }
        if (parts.length == 2) {
            return new Locale(language, parts[1].toUpperCase(Locale.ROOT));
        }
        return new Locale(language, parts[1].toUpperCase(Locale.ROOT), parts[2]);
    }

    /**
     * Best effort English display name, for example "German (Germany)" for {@code de_de}.
     * Falls back to the label AEM itself uses, then to the raw code.
     */
    static String displayName(String aemLanguageCode, String aemLabel) {
        Locale locale = toLocale(aemLanguageCode);
        if (locale != null) {
            String displayName = locale.getDisplayName(Locale.ENGLISH);
            if (!displayName.isEmpty() && !displayName.equalsIgnoreCase(aemLanguageCode)) {
                return displayName;
            }
        }
        if (aemLabel != null && !aemLabel.trim().isEmpty()) {
            return aemLabel;
        }
        return aemLanguageCode;
    }

    /**
     * Normalises to lower case with underscores so configuration keys and AEM codes match.
     */
    static String normalise(String aemLanguageCode) {
        if (aemLanguageCode == null) {
            return "";
        }
        return aemLanguageCode.trim().replace('-', '_').toLowerCase(Locale.ROOT);
    }

    /**
     * The language part only, so {@code de_at} can fall back to guidance configured for {@code de}.
     */
    static String languageOnly(String aemLanguageCode) {
        String normalised = normalise(aemLanguageCode);
        int separator = normalised.indexOf('_');
        return separator > 0 ? normalised.substring(0, separator) : normalised;
    }

    /**
     * True when both codes resolve to the same language and region, meaning there is nothing to translate.
     */
    static boolean sameLanguage(String source, String target) {
        String a = normalise(source);
        String b = normalise(target);
        if (a.isEmpty() || b.isEmpty()) {
            return false;
        }
        return a.equals(b);
    }
}
