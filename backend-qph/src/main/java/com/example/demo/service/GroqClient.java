package com.example.demo.service;

import com.example.demo.dto.AiUsage;
import com.example.demo.exception.AiGatewayException;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.List;
import java.util.Map;

/**
 * Cliente Groq/xAI compatible con OpenAI, dentro de Spring.
 * Ya no hay FastAPI en el camino crítico.
 */
@Service
public class GroqClient {

    @Value("${app.ai.base-url:https://api.groq.com/openai/v1}")
    private String baseUrl;

    @Value("${app.ai.api-key:}")
    private String apiKey;

    @Value("${app.ai.model:qwen/qwen3.8-27b}")
    private String model;

    @Value("${app.ai.max-tokens:400}")
    private int maxTokens;

    public boolean isConfigured() {
        return apiKey != null && !apiKey.isBlank();
    }

    public String modelName() {
        return model;
    }

    public LlmAnswer ask(String question, String context) {
        if (!isConfigured()) {
            throw new AiGatewayException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Falta OPENAI_API_KEY para el LLM.");
        }

        String userContent = "Contexto de stock (datos reales de Spring):\n"
                + context + "\n\nPregunta: " + question;

        Map<String, Object> body = Map.of(
                "model", model,
                "temperature", 0.1,
                "max_tokens", maxTokens,
                "messages", List.of(
                        Map.of("role", "system",
                                "content", "Eres un asistente de stock. Responde en español, "
                                        + "breve y sin inventar datos."),
                        Map.of("role", "user", "content", userContent)
                )
        );

        try {
            JsonNode response = RestClient.builder()
                    .baseUrl(baseUrl.replaceAll("/+$", ""))
                    .build()
                    .post()
                    .uri("/chat/completions")
                    .header("Authorization", "Bearer " + apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);

            if (response == null) {
                throw new AiGatewayException(HttpStatus.BAD_GATEWAY,
                        "El LLM no devolvió respuesta.");
            }
            JsonNode choices = response.path("choices");
            if (!choices.isArray() || choices.isEmpty()) {
                throw new AiGatewayException(HttpStatus.BAD_GATEWAY,
                        "El LLM no devolvió candidatos.");
            }
            String answer = choices.get(0).path("message").path("content").asText("");
            if (answer.isBlank()) {
                throw new AiGatewayException(HttpStatus.BAD_GATEWAY,
                        "El LLM devolvió una respuesta vacía.");
            }

            JsonNode usage = response.path("usage");
            AiUsage tokens = AiUsage.builder()
                    .promptTokens(usage.path("prompt_tokens").asInt(0))
                    .completionTokens(usage.path("completion_tokens").asInt(0))
                    .totalTokens(usage.path("total_tokens").asInt(0))
                    .build();

            return new LlmAnswer(answer, response.path("model").asText(model), tokens);

        } catch (RestClientResponseException ex) {
            int status = ex.getStatusCode().value();
            if (status == 429) {
                throw new AiGatewayException(HttpStatus.TOO_MANY_REQUESTS,
                        "El LLM alcanzó su límite de peticiones.");
            }
            if (status == 401 || status == 403) {
                throw new AiGatewayException(HttpStatus.BAD_GATEWAY,
                        "La API key del LLM fue rechazada.");
            }
            if (status == 404) {
                throw new AiGatewayException(HttpStatus.BAD_GATEWAY,
                        "El modelo '" + model + "' no existe en el proveedor.");
            }
            throw new AiGatewayException(HttpStatus.BAD_GATEWAY,
                    "El LLM respondió con error HTTP " + status + ".");
        } catch (ResourceAccessException ex) {
            throw new AiGatewayException(HttpStatus.SERVICE_UNAVAILABLE,
                    "No se pudo conectar con el LLM.");
        }
    }

    /**
     * Llamada genérica con system prompt propio (por ejemplo, redacción de correos).
     */
    public LlmAnswer askWithSystem(String system, String userContent) {
        if (!isConfigured()) {
            throw new AiGatewayException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Falta OPENAI_API_KEY para el LLM.");
        }

        Map<String, Object> body = Map.of(
                "model", model,
                "temperature", 0.2,
                "max_tokens", maxTokens,
                "messages", List.of(
                        Map.of("role", "system", "content", system),
                        Map.of("role", "user", "content", userContent)
                )
        );

        try {
            JsonNode response = RestClient.builder()
                    .baseUrl(baseUrl.replaceAll("/+$", ""))
                    .build()
                    .post()
                    .uri("/chat/completions")
                    .header("Authorization", "Bearer " + apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);

            if (response == null) {
                throw new AiGatewayException(HttpStatus.BAD_GATEWAY,
                        "El LLM no devolvió respuesta.");
            }
            JsonNode choices = response.path("choices");
            if (!choices.isArray() || choices.isEmpty()) {
                throw new AiGatewayException(HttpStatus.BAD_GATEWAY,
                        "El LLM no devolvió candidatos.");
            }
            String answer = choices.get(0).path("message").path("content").asText("");
            if (answer.isBlank()) {
                throw new AiGatewayException(HttpStatus.BAD_GATEWAY,
                        "El LLM devolvió una respuesta vacía.");
            }

            JsonNode usage = response.path("usage");
            AiUsage tokens = AiUsage.builder()
                    .promptTokens(usage.path("prompt_tokens").asInt(0))
                    .completionTokens(usage.path("completion_tokens").asInt(0))
                    .totalTokens(usage.path("total_tokens").asInt(0))
                    .build();

            return new LlmAnswer(answer, response.path("model").asText(model), tokens);

        } catch (RestClientResponseException ex) {
            int status = ex.getStatusCode().value();
            if (status == 429) {
                throw new AiGatewayException(HttpStatus.TOO_MANY_REQUESTS,
                        "El LLM alcanzó su límite de peticiones.");
            }
            if (status == 401 || status == 403) {
                throw new AiGatewayException(HttpStatus.BAD_GATEWAY,
                        "La API key del LLM fue rechazada.");
            }
            throw new AiGatewayException(HttpStatus.BAD_GATEWAY,
                    "El LLM respondió con error HTTP " + status + ".");
        } catch (ResourceAccessException ex) {
            throw new AiGatewayException(HttpStatus.SERVICE_UNAVAILABLE,
                    "No se pudo conectar con el LLM.");
        }
    }

    public record LlmAnswer(String answer, String model, AiUsage usage) {
    }
}
