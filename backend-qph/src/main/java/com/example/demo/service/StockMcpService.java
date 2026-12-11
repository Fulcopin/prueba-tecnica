package com.example.demo.service;

import com.example.demo.entity.Product;
import com.example.demo.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Tools MCP de stock: SOLO LECTURA.
 * El agente puede consultar productos/stock, pero nunca escribir por aquí.
 */
@Service
@RequiredArgsConstructor
public class StockMcpService {

    private final ProductRepository productRepository;

    public List<Map<String, Object>> tools() {
        List<Map<String, Object>> tools = new ArrayList<>();

        tools.add(tool("listar_productos",
                "Lista productos con id, nombre, precio y stock.",
                schema(Map.of())));

        tools.add(tool("consultar_stock",
                "Consulta stock y precio de un producto por id.",
                schema(Map.of(
                        "productId", Map.of("type", "integer",
                                "description", "Id del producto")))));

        tools.add(tool("verificar_disponibilidad",
                "Verifica si hay stock suficiente para una cantidad.",
                schema(Map.of(
                        "productId", Map.of("type", "integer"),
                        "cantidad", Map.of("type", "integer", "minimum", 1)))));

        tools.add(tool("stock_bajo",
                "Lista productos con stock menor o igual al umbral.",
                schema(Map.of(
                        "umbral", Map.of("type", "integer", "default", 5)))));

        tools.add(tool("resumen_stock",
                "Resumen de inventario: productos, unidades y valor.",
                schema(Map.of())));

        return tools;
    }

    public Object call(String name, Map<String, Object> arguments) {
        Map<String, Object> args = arguments == null ? Map.of() : arguments;
        return switch (name) {
            case "listar_productos" -> listarProductos();
            case "consultar_stock" -> consultarStock(longArg(args, "productId"));
            case "verificar_disponibilidad" -> verificarDisponibilidad(
                    longArg(args, "productId"), intArg(args, "cantidad"));
            case "stock_bajo" -> stockBajo(intArg(args, "umbral", 5));
            case "resumen_stock" -> resumenStock();
            default -> throw new IllegalArgumentException("Tool MCP desconocida: " + name);
        };
    }

    public Map<String, Object> listarProductos() {
        List<Map<String, Object>> items = productRepository.findAll().stream()
                .map(this::productMap)
                .toList();
        return Map.of("productos", items, "total", items.size());
    }

    public Map<String, Object> consultarStock(Long productId) {
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Producto no encontrado con id: " + productId));
        return productMap(product);
    }

    public Map<String, Object> verificarDisponibilidad(Long productId, int cantidad) {
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Producto no encontrado con id: " + productId));
        if (cantidad < 1) {
            throw new IllegalArgumentException("cantidad debe ser al menos 1");
        }
        Map<String, Object> result = productMap(product);
        result.put("cantidad", cantidad);
        result.put("suficiente", product.getStock() >= cantidad);
        result.put("faltante", Math.max(0, cantidad - product.getStock()));
        return result;
    }

    public Map<String, Object> stockBajo(int umbral) {
        int limit = Math.max(0, umbral);
        List<Map<String, Object>> items = productRepository.findAll().stream()
                .filter(product -> product.getStock() <= limit)
                .map(this::productMap)
                .toList();
        return Map.of("umbral", limit, "productos", items, "total", items.size());
    }

    public Map<String, Object> resumenStock() {
        List<Product> products = productRepository.findAll();
        int units = products.stream().mapToInt(Product::getStock).sum();
        BigDecimal value = products.stream()
                .map(product -> product.getPrecio()
                        .multiply(BigDecimal.valueOf(product.getStock())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        long low = products.stream().filter(product -> product.getStock() <= 5).count();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("productos", products.size());
        result.put("unidades", units);
        result.put("productos_stock_bajo", low);
        result.put("valor_inventario", value);
        return result;
    }

    private Map<String, Object> productMap(Product product) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", product.getId());
        item.put("nombre", product.getNombre());
        item.put("precio", product.getPrecio());
        item.put("stock", product.getStock());
        return item;
    }

    private Map<String, Object> tool(String name, String description, Map<String, Object> inputSchema) {
        Map<String, Object> tool = new LinkedHashMap<>();
        tool.put("name", name);
        tool.put("description", description);
        tool.put("inputSchema", inputSchema);
        return tool;
    }

    private Map<String, Object> schema(Map<String, Object> properties) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("additionalProperties", false);
        return schema;
    }

    private Long longArg(Map<String, Object> args, String key) {
        Object value = args.get(key);
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text) {
            return Long.parseLong(text);
        }
        throw new IllegalArgumentException("Falta el argumento '" + key + "'.");
    }

    private int intArg(Map<String, Object> args, String key) {
        Object value = args.get(key);
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text) {
            return Integer.parseInt(text);
        }
        throw new IllegalArgumentException("Falta el argumento '" + key + "'.");
    }

    private int intArg(Map<String, Object> args, String key, int defaultValue) {
        Object value = args.get(key);
        if (value == null) {
            return defaultValue;
        }
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            return Integer.parseInt(text);
        }
        return defaultValue;
    }
}
