package com.example.demo.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Redacta la introducción de los correos con Groq.
 *
 * El LLM no recibe la responsabilidad de precios, stock ni totales: solo
 * escribe una frase de cortesía. Los datos exactos se agregan después con una
 * plantilla determinista.
 */
@Service
@RequiredArgsConstructor
public class ReplyComposerService {

    private final GroqClient groqClient;

    public ComposeResult composeIntro(String scenario, String productName) {
        if (!groqClient.isConfigured()) {
            return new ComposeResult("Hola,", "template", 0, false);
        }

        String system = """
                Eres un asistente comercial B2B. Escribe SOLO una frase breve de
                saludo o confirmación en español para un correo.
                No inventes precios, stock, fechas, totales ni números.
                No uses cifras ni el símbolo $. Máximo 30 palabras.
                """;
        String user = "Escenario: " + scenario + "\nProducto: " + productName;

        try {
            GroqClient.LlmAnswer answer = groqClient.askWithSystem(system, user);
            String text = answer.answer()
                    .replace("\r", " ")
                    .replace("\n", " ")
                    .replaceAll("^[\"“”']+|[\"“”']+$", "")
                    .replaceAll("\\s+", " ")
                    .trim();

            if (text.isBlank()
                    || text.length() > 240
                    || text.contains("$")
                    || text.contains("%")
                    || text.contains("€")) {
                return new ComposeResult("Hola,", "template", 0, false);
            }

            return new ComposeResult(
                    text,
                    answer.model(),
                    answer.usage() == null ? 0 : answer.usage().getTotalTokens(),
                    true);
        } catch (Exception ex) {
            return new ComposeResult("Hola,", "template", 0, false);
        }
    }

    public record ComposeResult(String text, String model, int tokens, boolean generated) {
    }
}
