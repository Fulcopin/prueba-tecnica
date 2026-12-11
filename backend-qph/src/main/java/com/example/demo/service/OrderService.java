package com.example.demo.service;

import com.example.demo.dto.OrderDTO;
import com.example.demo.dto.OrderEventDTO;
import com.example.demo.entity.EmailMessage;
import com.example.demo.entity.Order;
import com.example.demo.entity.OrderEvent;
import com.example.demo.exception.ResourceNotFoundException;
import com.example.demo.repository.OrderEventRepository;
import com.example.demo.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Órdenes B2B con etapas:
 * 1 Recibida · 2 En revisión · 3 Aprobada · 4 En ERP.
 *
 * La aprobación humana es la única que mueve 2 → 3 → 4 y crea la venta.
 * Cada transición deja un evento en order_events.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class OrderService {

    public static final int STAGE_RECIBIDA = 1;
    public static final int STAGE_REVISION = 2;
    public static final int STAGE_APROBADA = 3;
    public static final int STAGE_ERP = 4;

    private final OrderRepository orderRepository;
    private final OrderEventRepository eventRepository;

    public Order createFromEmail(EmailMessage email, Map<String, Object> preview) {
        Optional<Order> existing = orderRepository.findByEmailId(email.getId());
        if (existing.isPresent()) {
            return existing.get();
        }

        Order order = Order.builder()
                .emailId(email.getId())
                .customerEmail(email.getSender())
                .productId(number(preview.get("productId")).longValue())
                .productName(String.valueOf(preview.get("productName")))
                .quantity(number(preview.get("quantity")).intValue())
                .unitPrice(decimal(preview.get("unitPrice")))
                .subtotal(decimal(preview.get("subtotal")))
                .iva(decimal(preview.get("iva")))
                .total(decimal(preview.get("total")))
                .stage(STAGE_REVISION)
                .status("PENDIENTE_APROBACION")
                .guardianStatus(email.getGuardianStatus())
                .createdAt(LocalDateTime.now())
                .build();
        order = orderRepository.save(order);

        event(order, "PROPUESTA_VALIDADA", STAGE_RECIBIDA, STAGE_REVISION, "agente",
                "Guardian=" + email.getGuardianStatus() + "; total=" + order.getTotal());

        return order;
    }

    public Order markApproved(Long orderId, Long saleId, String actor) {
        Order order = getEntity(orderId);
        if (!"PENDIENTE_APROBACION".equals(order.getStatus())) {
            throw new IllegalStateException("La orden no está pendiente de aprobación.");
        }

        order.setStage(STAGE_APROBADA);
        order.setStatus("APROBADA");
        order.setApprovedAt(LocalDateTime.now());
        order.setApprovedBy(actor);
        orderRepository.save(order);
        event(order, "APROBADA", STAGE_REVISION, STAGE_APROBADA, actor,
                "Aprobación humana; venta=" + saleId);

        order.setStage(STAGE_ERP);
        order.setStatus("EN_ERP");
        order.setSaleId(saleId);
        orderRepository.save(order);
        event(order, "VENTA_GENERADA", STAGE_APROBADA, STAGE_ERP, actor,
                "Venta #" + saleId + " registrada y stock descontado");

        return order;
    }

    public Order markRejected(Long orderId, String reason, String actor) {
        Order order = getEntity(orderId);
        order.setStatus("RECHAZADA");
        order.setStage(STAGE_REVISION);
        orderRepository.save(order);
        event(order, "RECHAZADA", STAGE_REVISION, STAGE_REVISION, actor, reason);
        return order;
    }

    public Optional<Order> findByEmailId(Long emailId) {
        return orderRepository.findByEmailId(emailId);
    }

    public List<OrderDTO> list(String status) {
        List<Order> orders = status == null || status.isBlank()
                ? orderRepository.findAllByOrderByIdDesc()
                : orderRepository.findByStatusOrderByIdDesc(status);
        return orders.stream().map(order -> toDTO(order, true)).toList();
    }

    public OrderDTO find(Long id) {
        return toDTO(getEntity(id), true);
    }

    public Order getEntity(Long id) {
        return orderRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Orden no encontrada con id: " + id));
    }

    public OrderDTO toDTO(Order order, boolean includeEvents) {
        List<OrderEventDTO> events = includeEvents
                ? eventRepository.findByOrderIdOrderByIdAsc(order.getId()).stream()
                .map(this::toEventDTO)
                .toList()
                : List.of();

        return OrderDTO.builder()
                .id(order.getId())
                .emailId(order.getEmailId())
                .customerEmail(order.getCustomerEmail())
                .productId(order.getProductId())
                .productName(order.getProductName())
                .quantity(order.getQuantity())
                .unitPrice(order.getUnitPrice())
                .subtotal(order.getSubtotal())
                .iva(order.getIva())
                .total(order.getTotal())
                .stage(order.getStage())
                .stageLabel(stageLabel(order.getStage()))
                .status(order.getStatus())
                .guardianStatus(order.getGuardianStatus())
                .saleId(order.getSaleId())
                .createdAt(order.getCreatedAt())
                .approvedAt(order.getApprovedAt())
                .approvedBy(order.getApprovedBy())
                .events(events)
                .build();
    }

    private void event(Order order, String type, Integer from, Integer to,
                       String actor, String detail) {
        eventRepository.save(OrderEvent.builder()
                .orderId(order.getId())
                .eventType(type)
                .fromStage(from)
                .toStage(to)
                .actor(actor)
                .detail(detail)
                .createdAt(LocalDateTime.now())
                .build());
    }

    private OrderEventDTO toEventDTO(OrderEvent event) {
        return OrderEventDTO.builder()
                .id(event.getId())
                .eventType(event.getEventType())
                .fromStage(event.getFromStage())
                .toStage(event.getToStage())
                .actor(event.getActor())
                .detail(event.getDetail())
                .createdAt(event.getCreatedAt())
                .build();
    }

    public String stageLabel(Integer stage) {
        if (stage == null) {
            return "—";
        }
        return switch (stage) {
            case STAGE_RECIBIDA -> "1 · Recibida";
            case STAGE_REVISION -> "2 · En revisión";
            case STAGE_APROBADA -> "3 · Aprobada";
            case STAGE_ERP -> "4 · En ERP";
            default -> "Etapa " + stage;
        };
    }

    private Number number(Object value) {
        if (value instanceof Number number) {
            return number;
        }
        throw new IllegalArgumentException("La orden no tiene un dato numérico válido.");
    }

    private BigDecimal decimal(Object value) {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        throw new IllegalArgumentException("La orden no tiene un monto válido.");
    }
}
