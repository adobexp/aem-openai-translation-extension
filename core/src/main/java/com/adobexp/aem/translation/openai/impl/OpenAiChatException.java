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

/** Raised when the chat completions endpoint could not produce a usable translation batch. */
class OpenAiChatException extends Exception {

    private static final long serialVersionUID = 1L;

    OpenAiChatException(String message) {
        super(message);
    }

    OpenAiChatException(String message, Throwable cause) {
        super(message, cause);
    }
}
