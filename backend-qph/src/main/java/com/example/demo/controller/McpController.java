package com.example.demo.controller;

import com.example.demo.service.StockMcpService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Servidor MCP de stock sobre JSON-RPC 2.0 (HTTP).
 *
 * Métodos: initialize, tools/list, tools/call.
 * Es SOLO LECTURA: no existe ninguna tool que modifique stock/ventas.
 */
@RestController
@RequestMapping("/mcp")
@RequiredArgsConstructor
public class McpController {

    private final StockMcpService stockMcpService;
    private final ObjectMapper objectMapper;

    @PostMapping
    public ResponseEntity<Map<String, Object>> rpc(@RequestBody Map<String, Object> request) {
        Object id = request.get("id");
        String method = String.valueOf(request.get("method"));
        Object params = request.get("params");

        if (id == null) {
            // Notificación (initialized, etc.): MCP no espera respuesta.
            return ResponseEntity.noContent().build();
        }

        try {
            Object result = switch (method) {
                case "initialize" -> initialize();
                case "tools/list" -> Map.of("tools", stockMcpService.tools());
                case "tools/call" -> callTool(params);
                default -> throw new IllegalArgumentException("Método MCP no soportado: " + method);
            };
            return ResponseEntity.ok(response(id, result));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.ok(error(id, -32602, ex.getMessage()));
        } catch (Exception ex) {
            return ResponseEntity.ok(error(id, -32603, "Error interno del MCP."));
        }
    }

    private Map<String, Object> initialize() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("protocolVersion", "2024-11-05");
        result.put("capabilities", Map.of("tools", Map.of()));
        result.put("serverInfo", Map.of(
                "name", "qph-stock-mcp",
                "version", "1.0.0"
        ));
        return result;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> callTool(Object params) throws Exception {
        if (!(params instanceof Map<?, ?> rawParams)) {
            throw new IllegalArgumentException("params es requerido.");
        }
        Map<String, Object> paramsMap = (Map<String, Object>) rawParams;
        String name = String.valueOf(paramsMap.get("name"));
        Map<String, Object> arguments = paramsMap.get("arguments") instanceof Map<?, ?> rawArgs
                ? (Map<String, Object>) rawArgs
                : Map.of();

        Object result = stockMcpService.call(name, arguments);
        String text = objectMapper.writeValueAsString(result);

        Map<String, Object> content = new LinkedHashMap<>();
        content.put("content", List.of(Map.of("type", "text", "text", text)));
        content.put("isError", false);
        return content;
    }

    private Map<String, Object> response(Object id, Object result) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("jsonrpc", "2.0");
        response.put("id", id);
        response.put("result", result);
        return response;
    }

    private Map<String, Object> error(Object id, int code, String message) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("jsonrpc", "2.0");
        response.put("id", id);
        response.put("error", Map.of("code", code, "message", message));
        return response;
    }
}
