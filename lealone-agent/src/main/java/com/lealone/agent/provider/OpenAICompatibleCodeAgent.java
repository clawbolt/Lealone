/*
 * Copyright Lealone Database Group.
 * Licensed under the Server Side Public License, v 1.
 * Initial Developer: zhh
 */
package com.lealone.agent.provider;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import com.lealone.agent.AppCodeAgent;
import com.lealone.common.exceptions.DbException;
import com.lealone.orm.json.JsonArray;
import com.lealone.orm.json.JsonObject;

public class OpenAICompatibleCodeAgent extends AppCodeAgent {

    private String baseUrl;
    private String openAIModel;

    public OpenAICompatibleCodeAgent() {
        super("openai");
    }

    @Override
    public synchronized void init(Map<String, String> config) {
        if (!isInited()) {
            baseUrl = getValue(config, "BASE_URL");
            if (baseUrl == null)
                baseUrl = getProviderValue(config, "OPENAI_BASE_URL");
            openAIModel = getProviderValue(config, "OPENAI_MODEL");
        }
        super.init(config);
        if (apiKey == null)
            apiKey = getProviderValue(config, "OPENAI_API_KEY");
    }

    @Override
    protected void afterInit() {
        if (model == null)
            model = openAIModel;
        if (url == null)
            url = toChatCompletionsUrl(baseUrl != null && !baseUrl.isBlank() ? baseUrl
                    : "https://api.openai.com/v1");
    }

    @Override
    public String send(String userPrompt, AtomicReference<String> previousResponseId) {
        try {
            if (model == null || model.isBlank())
                throw new IllegalStateException("OpenAI-compatible provider requires a model");
            HttpURLConnection connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/json");
            if (apiKey != null && !apiKey.isBlank())
                connection.setRequestProperty("Authorization", "Bearer " + apiKey);
            connection.setDoOutput(true);

            JsonArray messages = new JsonArray();
            messages.add(new JsonObject().put("role", "user").put("content", userPrompt));
            JsonObject request = new JsonObject();
            request.put("model", model);
            request.put("messages", messages);
            request.put("stream", false);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(request.encode().getBytes(StandardCharsets.UTF_8));
            }

            int code = connection.getResponseCode();
            String response = readResponse(connection, code);
            connection.disconnect();
            if (code < 200 || code >= 300)
                throw new IllegalStateException(
                        "OpenAI-compatible provider request failed, HTTP " + code + ": " + response);

            JsonObject json = new JsonObject(response);
            JsonArray choices = json.getJsonArray("choices");
            if (choices == null || choices.size() == 0)
                throw new IllegalStateException("OpenAI-compatible provider response has no choices");
            JsonObject choice = choices.getJsonObject(0);
            JsonObject message = choice.getJsonObject("message");
            if (message == null)
                throw new IllegalStateException("OpenAI-compatible provider response has no message");
            return message.getString("content", "");
        } catch (Exception e) {
            throw DbException.convert(e);
        }
    }

    static String toChatCompletionsUrl(String baseUrl) {
        String value = baseUrl.trim();
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        if (value.endsWith("/chat/completions"))
            return value;
        return value + "/chat/completions";
    }

    private static String readResponse(HttpURLConnection connection, int code) throws Exception {
        InputStream in = code >= 200 && code < 300 ? connection.getInputStream()
                : connection.getErrorStream();
        if (in == null)
            return "";
        try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            StringBuilder response = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                response.append(line);
            }
            return response.toString();
        }
    }

    private String getProviderValue(Map<String, String> config, String key) {
        String v = getValue(config, key);
        if (v == null)
            v = System.getenv(key);
        if (v == null)
            v = System.getenv(key.toLowerCase());
        if (v == null)
            v = System.getProperty(key);
        if (v == null)
            v = System.getProperty(key.toLowerCase());
        return v != null && v.isBlank() ? null : v;
    }
}
