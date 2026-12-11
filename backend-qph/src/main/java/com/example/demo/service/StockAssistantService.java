package com.example.demo.service;

import com.example.demo.dto.ProductDTO;
import com.example.demo.dto.StockAnswer;
import com.example.demo.dto.StockQuestion;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Arma el contexto de stock con datos reales de Spring y pide la redacción al
 * LLM. Todo ocurre dentro de Spring: no hay FastAPI ni gateway intermedio.
 * Nunca escribe stock: la venta sigue siendo POST /api/sales.
 */
@Service
@RequiredArgsConstructor
public class StockAssistantService {

    private final ProductService productService;
    private final GroqClient groqClient;

    public StockAnswer ask(StockQuestion request) {
        ProductDTO product = productService.findById(request.getProductId());

        String requested = request.getQuantity() == null
                ? "no indicada"
                : request.getQuantity() + " unidades";
        String availability = request.getQuantity() == null
                ? "no se puede determinar sin cantidad"
                : (product.getStock() >= request.getQuantity()
                ? "sí alcanza"
                : "no alcanza; faltan " + (request.getQuantity() - product.getStock()));

        String context = String.format(
                "Producto: %s. Stock disponible: %d unidades. Precio unitario: %s. "
                        + "Cantidad que el usuario quiere vender: %s. "
                        + "Disponibilidad: %s. "
                        + "La venta se registra con POST /api/sales; el stock se descuenta "
                        + "en la misma transacción. IVA: 15%%. No inventes stock ni precios.",
                product.getNombre(), product.getStock(), product.getPrecio(),
                requested, availability);

        GroqClient.LlmAnswer answer = groqClient.ask(request.getQuestion().trim(), context);

        return StockAnswer.builder()
                .answer(answer.answer())
                .model(answer.model())
                .usage(answer.usage())
                .productId(product.getId())
                .productName(product.getNombre())
                .stock(product.getStock())
                .unitPrice(product.getPrecio())
                .build();
    }
}
