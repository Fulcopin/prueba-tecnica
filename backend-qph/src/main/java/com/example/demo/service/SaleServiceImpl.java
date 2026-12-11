package com.example.demo.service;

import com.example.demo.dto.SaleRequest;
import com.example.demo.dto.SaleResponse;
import com.example.demo.entity.Product;
import com.example.demo.entity.Sale;
import com.example.demo.exception.InsufficientStockException;
import com.example.demo.exception.ResourceNotFoundException;
import com.example.demo.repository.ProductRepository;
import com.example.demo.repository.SaleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
@Transactional
public class SaleServiceImpl implements SaleService {

    private static final BigDecimal IVA_RATE = new BigDecimal("0.15");
    private static final int MONEY_SCALE = 2;

    private final SaleRepository saleRepository;
    private final ProductRepository productRepository;

    @Override
    public SaleResponse create(SaleRequest request) {
        // Bloqueo pesimista: la fila del producto queda bloqueada hasta el commit.
        // Dos ventas simultáneas se serializan y la segunda vuelve a leer el stock
        // ya descontado por la primera.
        Product product = productRepository.findByIdForUpdate(request.getProductId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Producto no encontrado con id: " + request.getProductId()));

        if (product.getStock() < request.getQuantity()) {
            throw new InsufficientStockException(String.format(
                    "Stock insuficiente para '%s': disponible %d, solicitado %d",
                    product.getNombre(), product.getStock(), request.getQuantity()));
        }

        BigDecimal unitPrice = product.getPrecio().setScale(MONEY_SCALE, RoundingMode.HALF_UP);
        BigDecimal subtotal = unitPrice
                .multiply(BigDecimal.valueOf(request.getQuantity()))
                .setScale(MONEY_SCALE, RoundingMode.HALF_UP);
        BigDecimal iva = subtotal
                .multiply(IVA_RATE)
                .setScale(MONEY_SCALE, RoundingMode.HALF_UP);
        BigDecimal total = subtotal
                .add(iva)
                .setScale(MONEY_SCALE, RoundingMode.HALF_UP);

        // La venta y el descuento de stock viven en la misma transacción:
        // si algo falla después, ambos se revierten.
        product.setStock(product.getStock() - request.getQuantity());
        productRepository.save(product);

        Sale sale = Sale.builder()
                .product(product)
                .quantity(request.getQuantity())
                .unitPrice(unitPrice)
                .subtotal(subtotal)
                .iva(iva)
                .total(total)
                .soldAt(LocalDateTime.now())
                .build();

        return toDTO(saleRepository.save(sale));
    }

    private SaleResponse toDTO(Sale sale) {
        return SaleResponse.builder()
                .id(sale.getId())
                .productId(sale.getProduct().getId())
                .productName(sale.getProduct().getNombre())
                .quantity(sale.getQuantity())
                .unitPrice(sale.getUnitPrice())
                .subtotal(sale.getSubtotal())
                .iva(sale.getIva())
                .total(sale.getTotal())
                .soldAt(sale.getSoldAt())
                .build();
    }
}
