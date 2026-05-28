/*
 * Copyright Lealone Database Group.
 * Licensed under the Server Side Public License, v 1.
 * Initial Developer: zhh
 */
package com.lealone.agent.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.Test;

import com.lealone.agent.CodeAgent;
import com.lealone.agent.provider.OpenAICompatibleCodeAgent;
import com.lealone.orm.json.JsonArray;
import com.lealone.orm.json.JsonObject;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

public class OpenAICompatibleCodeAgentTest {

    @Test
    public void serviceLoaderRegistersOpenAIProvider() {
        Map<String, String> config = new HashMap<>();
        config.put("PROVIDER", "openai");
        config.put("MODEL", "loader-model");
        config.put("URL", "http://127.0.0.1:1/v1/chat/completions");

        CodeAgent agent = CodeAgent.getCodeAgent(config);

        assertEquals("openai", agent.getName());
        assertEquals(OpenAICompatibleCodeAgent.class, agent.getClass());
    }

    @Test
    public void sendsChatCompletionsRequestToBaseUrl() throws Exception {
        AtomicReference<String> auth = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        HttpServer server = createServer("/v1/chat/completions", auth, body, "ok");
        try {
            server.start();

            Map<String, String> config = new HashMap<>();
            config.put("BASE_URL", "http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
            config.put("MODEL", "test-model");
            config.put("API_KEY", "test-key");
            OpenAICompatibleCodeAgent agent = new OpenAICompatibleCodeAgent();
            agent.init(config);

            assertEquals("ok", agent.send("hello", null));
            assertEquals("Bearer test-key", auth.get());

            JsonObject request = new JsonObject(body.get());
            assertEquals("test-model", request.getString("model"));
            assertEquals(Boolean.FALSE, request.getBoolean("stream"));
            assertFalse(request.containsKey("thinking"));
            JsonArray messages = request.getJsonArray("messages");
            assertEquals(1, messages.size());
            JsonObject message = messages.getJsonObject(0);
            assertEquals("user", message.getString("role"));
            assertEquals("hello", message.getString("content"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    public void respectsFullEndpointUrlAndOptionalApiKey() throws Exception {
        AtomicReference<String> auth = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        HttpServer server = createServer("/custom/chat/completions", auth, body, "pong");
        try {
            server.start();

            Map<String, String> config = new HashMap<>();
            config.put("URL", "http://127.0.0.1:" + server.getAddress().getPort()
                    + "/custom/chat/completions");
            config.put("MODEL", "local-model");
            OpenAICompatibleCodeAgent agent = new OpenAICompatibleCodeAgent();
            agent.init(config);

            assertEquals("pong", agent.send("ping", null));
            assertNull(auth.get());
            assertEquals("local-model", new JsonObject(body.get()).getString("model"));
        } finally {
            server.stop(0);
        }
    }

    private static HttpServer createServer(String path, AtomicReference<String> auth,
            AtomicReference<String> body, String responseText) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(path, exchange -> {
            try {
                auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
                body.set(read(exchange.getRequestBody()));
                write(exchange, responseText);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        return server;
    }

    private static String read(InputStream in) throws Exception {
        try (in) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static void write(HttpExchange exchange, String text) throws Exception {
        byte[] response = ("{\"choices\":[{\"message\":{\"content\":\"" + text + "\"}}]}")
                .getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, response.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(response);
        }
    }
}
