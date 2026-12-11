package com.example.demo.service;

import com.example.demo.dto.EmailDTO;
import com.example.demo.dto.EmailRequest;
import com.example.demo.dto.SaleRequest;
import com.example.demo.dto.SaleResponse;
import com.example.demo.entity.EmailMessage;
import com.example.demo.entity.GuardianLog;
import com.example.demo.entity.Order;
import com.example.demo.entity.Product;
import com.example.demo.exception.EmailAlreadyProcessedException;
import com.example.demo.exception.GmailException;
import com.example.demo.exception.GmailNotConfiguredException;
import com.example.demo.exception.InsufficientStockException;
import com.example.demo.exception.ResourceNotFoundException;
import com.example.demo.repository.EmailRepository;
import com.example.demo.repository.GuardianLogRepository;
import com.example.demo.repository.ProductRepository;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.bsc.langgraph4j.CompiledGraph;
import org.bsc.langgraph4j.GraphStateException;
import org.bsc.langgraph4j.RunnableConfig;
import org.bsc.langgraph4j.StateGraph;
import org.bsc.langgraph4j.state.AgentState;
import org.bsc.langgraph4j.state.Channel;
import org.bsc.langgraph4j.state.Channels;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.bsc.langgraph4j.GraphDefinition.END;
import static org.bsc.langgraph4j.GraphDefinition.START;
import static org.bsc.langgraph4j.action.AsyncEdgeAction.edge_async;
import static org.bsc.langgraph4j.action.AsyncNodeAction.node_async;

/**
 * Agente de correo en Spring, orquestado con LangGraph4j.
 *
 * El estado del grafo contiene solo datos serializables (ids, textos, montos,
 * listas); las entidades JPA se releen en cada nodo. Así el grafo puede
 * checkpointearse sin intentar serializar proxies de Hibernate.
 *
 * cargar → interpretar → resolver_producto → validar
 *        ├── block → rechazar
 *        └── ok    → crear_venta
 *                     ├── ok    → responder
 *                     └── error → rechazar
 */
@Service
@RequiredArgsConstructor
public class EmailAgentService {

    private static final Pattern PRODUCT_ID = Pattern.compile(
            "(?i)(?:productId|producto_id|id_producto|producto)\\s*[=:#]\\s*(\\d+)");
    private static final Pattern QUANTITY = Pattern.compile(
            "(?i)(?:quantity|cantidad)\\s*[=:]\\s*(\\d+)");
    private static final Pattern NATURAL = Pattern.compile(
            "(?i)\\b(\\d{1,4})\\s*(?:unidades?|uds?|cajas?|piezas?|packs?)?\\s*"
                    + "(?:de\\s+)?([a-záéíóúñ][a-záéíóúñ0-9 \\-]{2,60})");

    private final EmailRepository emailRepository;
    private final GuardianLogRepository guardianLogRepository;
    private final ProductRepository productRepository;
    private final SaleService saleService;
    private final GmailService gmailService;
    private final OrderService orderService;
    private final ReplyComposerService replyComposer;

    private CompiledGraph<EmailAgentState> graph;

    @PostConstruct
    void buildGraph() {
        try {
            this.graph = new StateGraph<>(EmailAgentState.SCHEMA, EmailAgentState::new)
                    .addNode("cargar", node_async((EmailAgentState state) -> loadNode(state)))
                    .addNode("interpretar", node_async((EmailAgentState state) -> interpretNode(state)))
                    .addNode("resolver_producto", node_async((EmailAgentState state) -> resolveNode(state)))
                    .addNode("validar", node_async((EmailAgentState state) -> validateNode(state)))
                    .addNode("solicitar_aprobacion", node_async((EmailAgentState state) -> requestApprovalNode(state)))
                    .addNode("rechazar", node_async((EmailAgentState state) -> rejectNode(state)))
                    .addEdge(START, "cargar")
                    .addEdge("cargar", "interpretar")
                    .addEdge("interpretar", "resolver_producto")
                    .addEdge("resolver_producto", "validar")
                    .addConditionalEdges("validar",
                            edge_async((EmailAgentState state) ->
                                    "block".equals(state.guardianStatus()) ? "block" : "ok"),
                            Map.of("ok", "solicitar_aprobacion", "block", "rechazar"))
                    .addEdge("solicitar_aprobacion", END)
                    .addEdge("rechazar", END)
                    .compile();
        } catch (GraphStateException ex) {
            throw new IllegalStateException("No se pudo compilar el grafo de correo", ex);
        }
    }

    public List<EmailDTO> list(int limit) {
        int size = Math.max(1, Math.min(limit, 200));
        return emailRepository.findAllByOrderByIdDesc(PageRequest.of(0, size))
                .stream()
                .map(this::toDTO)
                .toList();
    }

    public EmailDTO simulate(EmailRequest request) {
        EmailMessage email = EmailMessage.builder()
                .source("simulated")
                .sender(request.getSender())
                .subject(request.getSubject() == null ? "" : request.getSubject())
                .body(request.getBody())
                .status("nuevo")
                .receivedAt(LocalDateTime.now())
                .build();
        return toDTO(emailRepository.save(email));
    }

    public EmailDTO process(Long id) {
        String currentStatus = emailRepository.findStatusById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Correo no encontrado con id: " + id));
        if ("respondido".equals(currentStatus) || "rechazado".equals(currentStatus)) {
            throw new EmailAlreadyProcessedException("El correo ya fue procesado.");
        }
        if ("pendiente_aprobacion".equals(currentStatus)) {
            throw new EmailAlreadyProcessedException(
                    "El pedido ya está pendiente de aprobación humana.");
        }

        EmailAgentState finalState = graph.invoke(
                        Map.of(EmailAgentState.EMAIL_ID, id),
                        RunnableConfig.empty())
                .orElseThrow(() -> new IllegalStateException("El grafo no devolvió estado final."));

        Long emailId = finalState.emailId() == null ? id : finalState.emailId();
        EmailMessage email = emailRepository.findById(emailId)
                .orElseThrow(() -> new ResourceNotFoundException("Correo no encontrado con id: " + emailId));
        return toDTO(email);
    }

    public Map<String, Object> sync(int limit) {
        if (!gmailService.isGmailMode()) {
            throw new GmailNotConfiguredException(
                    "Gmail no está configurado (EMAIL_MODE=gmail + credenciales).");
        }
        if (!gmailService.isConfigured()) {
            throw new GmailNotConfiguredException(
                    "Faltan GMAIL_CLIENT_ID, GMAIL_CLIENT_SECRET o GMAIL_REFRESH_TOKEN.");
        }

        List<GmailService.GmailMessage> messages = gmailService.fetchUnread(limit);
        int created = 0;
        int skipped = 0;
        for (GmailService.GmailMessage message : messages) {
            if (emailRepository.existsByGmailId(message.gmailId())) {
                skipped++;
                continue;
            }
            EmailMessage email = EmailMessage.builder()
                    .gmailId(message.gmailId())
                    .source("gmail")
                    .sender(message.sender())
                    .subject(message.subject() == null ? "" : message.subject())
                    .body(message.body())
                    .status("nuevo")
                    .receivedAt(LocalDateTime.now())
                    .build();
            emailRepository.save(email);
            created++;
        }
        return Map.of(
                "fetched", messages.size(),
                "new", created,
                "skipped", skipped,
                "mode", "gmail"
        );
    }

    public Map<String, Object> config() {
        return Map.of(
                "mode", gmailService.mode(),
                "gmail_configured", gmailService.isConfigured(),
                "smtp_configured", false
        );
    }

    public Map<String, Object> gmailStatus() {
        if (!gmailService.isGmailMode()) {
            throw new GmailNotConfiguredException(
                    "Gmail no está configurado (EMAIL_MODE=gmail + credenciales).");
        }
        return gmailService.profile();
    }

    /**
     * Aprobación humana: recién aquí se crea la venta y se descuenta stock.
     * Si el stock cambió desde la propuesta, SaleService responde 409 y el
     * pedido sigue pendiente.
     */
    public EmailDTO approve(Long id) {
        EmailMessage email = emailRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Correo no encontrado con id: " + id));

        if (!"pendiente_aprobacion".equals(email.getStatus())) {
            throw new EmailAlreadyProcessedException(
                    "El pedido no está pendiente de aprobación.");
        }
        if (!"pass".equals(email.getGuardianStatus())) {
            throw new EmailAlreadyProcessedException(
                    "El pedido no pasó Guardian; no se puede aprobar.");
        }

        Map<String, Object> preview = previewOf(email);
        Long productId = number(preview.get("productId")).longValue();
        Integer quantity = number(preview.get("quantity")).intValue();

        SaleResponse sale = saleService.create(new SaleRequest(productId, quantity));

        Order order = orderService.findByEmailId(email.getId())
                .orElseGet(() -> orderService.createFromEmail(email, preview));
        orderService.markApproved(order.getId(), sale.getId(), "humano");

        String subject = "Pedido aprobado - Venta " + sale.getId();
        var intro = replyComposer.composeIntro(
                "pedido aprobado y venta generada", sale.getProductName());
        String body = approvalBody(sale, stockAfter(sale.getProductId()), intro.text());
        String mode = sendReply(email, subject, body);
        boolean sendFailed = mode.startsWith("error:");

        List<Map<String, String>> trace = append(traceOf(email), "aprobacion_humana",
                "aprobado=humano; venta=" + sale.getId());
        Map<String, Object> traceMap = traceWithGuardian(trace, checksOf(email), "pass");
        traceMap.put("preview", preview);
        traceMap.put("approvedBy", "humano");
        putComposer(traceMap, intro);

        email.setStatus("respondido");
        email.setProcessedAt(LocalDateTime.now());
        email.setSaleId(sale.getId());
        email.setReplySubject(subject);
        email.setReplyBody(body);
        email.setReplyMode(mode);
        email.setGuardianStatus("pass");
        email.setError(sendFailed ? mode : null);
        email.setAgentTrace(traceMap);
        return toDTO(emailRepository.save(email));
    }

    public EmailDTO reject(Long id) {
        EmailMessage email = emailRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Correo no encontrado con id: " + id));
        if (!"pendiente_aprobacion".equals(email.getStatus())) {
            throw new EmailAlreadyProcessedException(
                    "El pedido no está pendiente de aprobación.");
        }

        List<Map<String, String>> trace = append(traceOf(email), "rechazo_humano",
                "rechazado por humano");
        Map<String, Object> traceMap = traceWithGuardian(trace, checksOf(email), "block");
        traceMap.put("preview", previewOf(email));

        orderService.findByEmailId(email.getId())
                .ifPresent(order -> orderService.markRejected(
                        order.getId(), "Rechazo humano del pedido", "humano"));

        email.setStatus("rechazado");
        email.setProcessedAt(LocalDateTime.now());
        email.setReplyMode("rechazo_humano");
        email.setGuardianStatus("block");
        email.setError("El pedido fue rechazado por un humano.");
        email.setAgentTrace(traceMap);
        return toDTO(emailRepository.save(email));
    }

    // ── Nodos del grafo ────────────────────────────────────────────────────

    private Map<String, Object> loadNode(EmailAgentState state) {
        EmailMessage email = requireEmail(state);
        if ("respondido".equals(email.getStatus()) || "rechazado".equals(email.getStatus())) {
            throw new EmailAlreadyProcessedException("El correo ya fue procesado.");
        }
        if ("pendiente_aprobacion".equals(email.getStatus())) {
            throw new EmailAlreadyProcessedException(
                    "El pedido ya está pendiente de aprobación humana.");
        }
        Map<String, Object> updates = new LinkedHashMap<>();
        updates.put(EmailAgentState.EMAIL_ID, email.getId());
        updates.put(EmailAgentState.SOURCE, email.getSource());
        updates.put(EmailAgentState.SENDER, email.getSender());
        updates.put(EmailAgentState.SUBJECT, email.getSubject());
        updates.put(EmailAgentState.BODY, email.getBody());
        updates.put(EmailAgentState.TRACE, append(state.trace(), "cargar", "email=" + email.getId()));
        return updates;
    }

    private Map<String, Object> interpretNode(EmailAgentState state) {
        Parsed parsed = parse(state.subject(), state.body());
        Map<String, Object> updates = new LinkedHashMap<>();
        updates.put(EmailAgentState.QUANTITY, parsed.quantity());
        updates.put(EmailAgentState.PRODUCT_TEXT, parsed.productText());
        if (parsed.productId() != null) {
            updates.put(EmailAgentState.PRODUCT_ID, parsed.productId());
        }
        updates.put(EmailAgentState.TRACE, append(state.trace(), "interpretar",
                "cantidad=" + parsed.quantity()
                        + ", texto=" + (parsed.productText().isBlank()
                        ? parsed.productId() : parsed.productText())));
        return updates;
    }

    private Map<String, Object> resolveNode(EmailAgentState state) {
        Product product = findProduct(state.productId(), state.productText());
        Map<String, Object> updates = new LinkedHashMap<>();
        if (product != null) {
            updates.put(EmailAgentState.PRODUCT_ID, product.getId());
            updates.put(EmailAgentState.PRODUCT_NAME, product.getNombre());
            updates.put(EmailAgentState.PRODUCT_PRICE, product.getPrecio());
            updates.put(EmailAgentState.PRODUCT_STOCK, product.getStock());
        }
        updates.put(EmailAgentState.TRACE, append(state.trace(), "resolver_producto",
                product == null ? "sin coincidencias"
                        : "producto=" + product.getNombre() + " (id=" + product.getId() + ")"));
        return updates;
    }

    private Map<String, Object> validateNode(EmailAgentState state) {
        Long emailId = state.emailId();
        List<Map<String, String>> checks = new ArrayList<>();

        check(checks, emailId, "EMAIL_CON_CONTENIDO",
                state.body() != null && !state.body().isBlank() ? "pass" : "block",
                "cuerpo de " + (state.body() == null ? 0 : state.body().length()) + " caracteres");
        check(checks, emailId, "CANTIDAD_VALIDA",
                state.quantity() != null && state.quantity() >= 1 && state.quantity() <= 1000
                        ? "pass" : "block",
                "cantidad=" + state.quantity() + "; rango 1..1000");
        check(checks, emailId, "PRODUCTO_RESUELTO",
                state.productId() != null ? "pass" : "block",
                state.productId() == null ? "producto no identificado"
                        : "producto=" + state.productName());
        check(checks, emailId, "PRECIO_DESDE_BD",
                state.productPrice() != null && state.productPrice().signum() > 0 ? "pass" : "block",
                state.productPrice() == null ? "sin producto no hay precio"
                        : "precio=" + state.productPrice());
        boolean stockOk = state.productStock() != null && state.quantity() != null
                && state.productStock() >= state.quantity();
        check(checks, emailId, "STOCK_DISPONIBLE",
                stockOk ? "pass" : "block",
                state.productStock() == null ? "no se pudo consultar stock"
                        : "disponible " + state.productStock() + ", solicitado " + state.quantity());

        String guardian = aggregate(checks);
        Map<String, Object> updates = new LinkedHashMap<>();
        updates.put(EmailAgentState.CHECKS, checks);
        updates.put(EmailAgentState.GUARDIAN_STATUS, guardian);
        if ("block".equals(guardian)) {
            updates.put(EmailAgentState.ERROR, checks.stream()
                    .filter(check -> "block".equals(check.get("status")))
                    .map(check -> check.get("detail"))
                    .reduce((a, b) -> a + "; " + b)
                    .orElse("No se pudo validar la solicitud."));
        }
        updates.put(EmailAgentState.TRACE, append(state.trace(), "validar", "guardian=" + guardian));
        return updates;
    }

    /**
     * El agente NO escribe la venta. Solo deja una propuesta validada y un
     * borrador de respuesta; un humano debe aprobar en /api/emails/{id}/approve.
     */
    private Map<String, Object> requestApprovalNode(EmailAgentState state) {
        EmailMessage email = requireEmail(state);
        if (state.productId() == null || state.quantity() == null || state.productPrice() == null) {
            Map<String, Object> updates = new LinkedHashMap<>();
            updates.put(EmailAgentState.ERROR, "Datos incompletos para proponer el pedido.");
            updates.put(EmailAgentState.TRACE,
                    append(state.trace(), "solicitar_aprobacion", "datos incompletos"));
            return updates;
        }

        BigDecimal unitPrice = state.productPrice().setScale(2, RoundingMode.HALF_UP);
        BigDecimal subtotal = unitPrice.multiply(BigDecimal.valueOf(state.quantity()))
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal iva = subtotal.multiply(new BigDecimal("0.15"))
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal total = subtotal.add(iva).setScale(2, RoundingMode.HALF_UP);

        Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("productId", state.productId());
        preview.put("productName", state.productName());
        preview.put("quantity", state.quantity());
        preview.put("unitPrice", unitPrice);
        preview.put("subtotal", subtotal);
        preview.put("iva", iva);
        preview.put("total", total);
        preview.put("stockActual", state.productStock());

        Order order = orderService.createFromEmail(email, preview);
        preview.put("orderId", order.getId());

        String subject = "Pedido recibido - pendiente de aprobación";
        var intro = replyComposer.composeIntro(
                "pedido recibido y pendiente de aprobación", state.productName());
        String body = intro.text() + String.format(
                "%n%nRecibimos tu solicitud.%n%n"
                        + "Producto: %s%nCantidad: %d%n"
                        + "Precio unitario: $%.2f%nSubtotal: $%.2f%n"
                        + "IVA 15%%: $%.2f%nTotal estimado: $%.2f%n%n"
                        + "El pedido quedó pendiente de aprobación. "
                        + "Todavía no se confirmó la venta ni se descontó stock.%n%n"
                        + "Gracias.",
                state.productName(), state.quantity(), unitPrice, subtotal, iva, total);

        List<Map<String, String>> trace = append(state.trace(), "solicitar_aprobacion",
                "orden=" + order.getId() + "; pendiente de aprobación humana; total=" + total);

        email.setStatus("pendiente_aprobacion");
        email.setProcessedAt(LocalDateTime.now());
        email.setSaleId(null);
        email.setReplySubject(subject);
        email.setReplyBody(body);
        email.setReplyMode("borrador_pendiente");
        email.setGuardianStatus(state.guardianStatus());
        email.setError(null);
        Map<String, Object> traceMap = traceWithGuardian(trace, state.checks(), state.guardianStatus());
        traceMap.put("preview", preview);
        traceMap.put("approved", Boolean.FALSE);
        putComposer(traceMap, intro);
        email.setAgentTrace(traceMap);
        emailRepository.save(email);

        Map<String, Object> updates = new LinkedHashMap<>();
        updates.put(EmailAgentState.EMAIL_ID, email.getId());
        updates.put(EmailAgentState.STATUS, "pendiente_aprobacion");
        updates.put(EmailAgentState.TRACE, trace);
        return updates;
    }

    private Map<String, Object> rejectNode(EmailAgentState state) {
        EmailMessage email = requireEmail(state);
        String reason = state.error() == null || state.error().isBlank()
                ? "No se pudo validar la solicitud."
                : state.error();
        String subject = "No pudimos registrar tu venta";
        var intro = replyComposer.composeIntro(
                "pedido rechazado por una validación", state.productName());
        String body = intro.text() + String.format(
                "%n%nNo pudimos registrar la venta solicitada.%n%n"
                        + "Motivo: %s%n%n"
                        + "Si crees que es un error, responde a este correo con más detalles.%n"
                        + "Gracias.",
                reason);

        String mode = "borrador_rechazo";
        List<Map<String, String>> trace = append(state.trace(), "rechazar", reason);

        email.setStatus("rechazado");
        email.setProcessedAt(LocalDateTime.now());
        email.setReplySubject(subject);
        email.setReplyBody(body);
        email.setReplyMode(mode);
        email.setGuardianStatus("block");
        email.setError(reason);
        Map<String, Object> traceMap = traceWithGuardian(trace, state.checks(), "block");
        putComposer(traceMap, intro);
        email.setAgentTrace(traceMap);
        emailRepository.save(email);

        Map<String, Object> updates = new LinkedHashMap<>();
        updates.put(EmailAgentState.EMAIL_ID, email.getId());
        updates.put(EmailAgentState.STATUS, "rechazado");
        updates.put(EmailAgentState.TRACE, trace);
        return updates;
    }

    // ── Lógica de apoyo ────────────────────────────────────────────────────

    private EmailMessage requireEmail(EmailAgentState state) {
        return emailRepository.findById(state.emailId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Correo no encontrado con id: " + state.emailId()));
    }

    private String sendReply(EmailMessage email, String subject, String body) {
        if ("gmail".equals(email.getSource()) && gmailService.isGmailMode()) {
            try {
                return gmailService.send(email.getSender(), subject, body);
            } catch (GmailException | GmailNotConfiguredException ex) {
                return "error: " + ex.getMessage();
            }
        }
        return "simulado";
    }

    private Parsed parse(String subject, String body) {
        String text = (subject == null ? "" : subject)
                + "\n" + (body == null ? "" : body);

        Matcher productId = PRODUCT_ID.matcher(text);
        Matcher quantity = QUANTITY.matcher(text);
        if (productId.find() && quantity.find()) {
            return new Parsed(
                    Integer.parseInt(quantity.group(1)),
                    "",
                    Long.parseLong(productId.group(1))
            );
        }

        Matcher natural = NATURAL.matcher(text);
        if (natural.find()) {
            return new Parsed(
                    Integer.parseInt(natural.group(1)),
                    cleanProductText(natural.group(2)),
                    null
            );
        }
        return new Parsed(null, "", null);
    }

    private String cleanProductText(String value) {
        String text = value.split("(?i)\\s+(?:para\\s+(?:mi|la|el|una|un)\\b|por\\s+favor|gracias|urgente)")[0];
        text = text.replaceAll("(?i)\\b(por favor|gracias|urgente|para hoy|para mañana)\\b", " ");
        text = text.replaceAll("\\s+", " ").trim();
        return text.length() > 80 ? text.substring(0, 80) : text;
    }

    private Product findProduct(Long productId, String productText) {
        if (productId != null) {
            return productRepository.findById(productId).orElse(null);
        }
        String wanted = normalize(productText);
        if (wanted.isBlank()) {
            return null;
        }

        List<Product> products = productRepository.findAll();
        Optional<Product> exact = products.stream()
                .filter(product -> normalize(product.getNombre()).equals(wanted))
                .findFirst();
        if (exact.isPresent()) {
            return exact.get();
        }

        Optional<Product> contains = products.stream()
                .filter(product -> normalize(product.getNombre()).contains(wanted)
                        || wanted.contains(normalize(product.getNombre())))
                .max((a, b) -> Integer.compare(a.getStock(), b.getStock()));
        if (contains.isPresent()) {
            return contains.get();
        }

        String singular = wanted.endsWith("s") ? wanted.substring(0, wanted.length() - 1) : wanted;
        return products.stream()
                .filter(product -> normalize(product.getNombre()).contains(singular))
                .max((a, b) -> Integer.compare(a.getStock(), b.getStock()))
                .orElse(null);
    }

    private String normalize(String value) {
        if (value == null) {
            return "";
        }
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFD);
        return normalized.replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).trim();
    }

    private void check(List<Map<String, String>> checks, Long emailId,
                       String rule, String status, String detail) {
        Map<String, String> item = new LinkedHashMap<>();
        item.put("rule", rule);
        item.put("status", status);
        item.put("detail", detail);
        checks.add(item);

        guardianLogRepository.save(GuardianLog.builder()
                .agent("email_agent")
                .emailId(emailId)
                .rule(rule)
                .status(status)
                .detail(detail)
                .createdAt(LocalDateTime.now())
                .build());
    }

    private String aggregate(List<Map<String, String>> checks) {
        if (checks.stream().anyMatch(check -> "block".equals(check.get("status")))) {
            return "block";
        }
        if (checks.stream().anyMatch(check -> "warn".equals(check.get("status")))) {
            return "warn";
        }
        return "pass";
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> previewOf(EmailMessage email) {
        Object raw = email.getAgentTrace() == null ? null : email.getAgentTrace().get("preview");
        if (raw instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        throw new EmailAlreadyProcessedException(
                "El pedido no tiene una propuesta válida para aprobar.");
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, String>> checksOf(EmailMessage email) {
        Object guardian = email.getAgentTrace() == null ? null : email.getAgentTrace().get("guardian");
        if (guardian instanceof Map<?, ?> guardianMap) {
            Object checks = guardianMap.get("checks");
            if (checks instanceof List<?> list) {
                return (List<Map<String, String>>) list;
            }
        }
        return List.of();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, String>> traceOf(EmailMessage email) {
        Object trace = email.getAgentTrace() == null ? null : email.getAgentTrace().get("trace");
        if (trace instanceof List<?> list) {
            return (List<Map<String, String>>) list;
        }
        return List.of();
    }

    private Number number(Object value) {
        if (value instanceof Number number) {
            return number;
        }
        throw new EmailAlreadyProcessedException(
                "La propuesta del pedido no tiene datos numéricos válidos.");
    }

    private String approvalBody(SaleResponse sale, String stockAfter, String intro) {
        return intro + String.format(
                "%n%nTu pedido fue aprobado. Registramos la venta #%d.%n%n"
                        + "Producto: %s%nCantidad: %d%n"
                        + "Precio unitario: $%.2f%nSubtotal: $%.2f%n"
                        + "IVA 15%%: $%.2f%nTotal: $%.2f%nStock restante: %s%n%n"
                        + "Gracias por tu compra.",
                sale.getId(), sale.getProductName(), sale.getQuantity(),
                sale.getUnitPrice(), sale.getSubtotal(), sale.getIva(), sale.getTotal(),
                stockAfter);
    }

    private void putComposer(Map<String, Object> traceMap,
                             ReplyComposerService.ComposeResult intro) {
        traceMap.put("composer", intro.generated() ? "groq" : "template");
        traceMap.put("composerModel", intro.model());
        traceMap.put("composerTokens", intro.tokens());
    }

    private Map<String, Object> traceWithGuardian(List<Map<String, String>> trace,
                                                  List<Map<String, String>> checks,
                                                  String status) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("trace", trace);
        Map<String, Object> guardian = new LinkedHashMap<>();
        guardian.put("status", status);
        guardian.put("checks", checks);
        result.put("guardian", guardian);
        return result;
    }

    private List<Map<String, String>> append(List<Map<String, String>> trace,
                                             String node, String detail) {
        List<Map<String, String>> result = new ArrayList<>(trace);
        Map<String, String> item = new LinkedHashMap<>();
        item.put("node", node);
        item.put("detail", detail == null ? "" : detail);
        result.add(item);
        return result;
    }

    private String stockAfter(Long productId) {
        if (productId == null) {
            return "—";
        }
        return productRepository.findById(productId)
                .map(product -> String.valueOf(product.getStock()))
                .orElse("—");
    }

    private EmailDTO toDTO(EmailMessage email) {
        return EmailDTO.builder()
                .id(email.getId())
                .gmailId(email.getGmailId())
                .source(email.getSource())
                .sender(email.getSender())
                .subject(email.getSubject())
                .body(email.getBody())
                .status(email.getStatus())
                .receivedAt(email.getReceivedAt())
                .processedAt(email.getProcessedAt())
                .saleId(email.getSaleId())
                .replySubject(email.getReplySubject())
                .replyBody(email.getReplyBody())
                .replyMode(email.getReplyMode())
                .agentTrace(email.getAgentTrace())
                .guardianStatus(email.getGuardianStatus())
                .error(email.getError())
                .build();
    }

    private record Parsed(Integer quantity, String productText, Long productId) {
    }

    public static class EmailAgentState extends AgentState {

        public static final String EMAIL_ID = "emailId";
        public static final String SOURCE = "source";
        public static final String SENDER = "sender";
        public static final String SUBJECT = "subject";
        public static final String BODY = "body";
        public static final String QUANTITY = "quantity";
        public static final String PRODUCT_TEXT = "productText";
        public static final String PRODUCT_ID = "productId";
        public static final String PRODUCT_NAME = "productName";
        public static final String PRODUCT_PRICE = "productPrice";
        public static final String PRODUCT_STOCK = "productStock";
        public static final String CHECKS = "checks";
        public static final String GUARDIAN_STATUS = "guardianStatus";
        public static final String SALE_ID = "saleId";
        public static final String SALE_PRODUCT_NAME = "saleProductName";
        public static final String SALE_QUANTITY = "saleQuantity";
        public static final String UNIT_PRICE = "unitPrice";
        public static final String SUBTOTAL = "subtotal";
        public static final String IVA = "iva";
        public static final String TOTAL = "total";
        public static final String STATUS = "status";
        public static final String ERROR = "error";
        public static final String TRACE = "trace";

        public static final Map<String, Channel<?>> SCHEMA = Map.ofEntries(
                Map.entry(EMAIL_ID, Channels.bare()),
                Map.entry(SOURCE, Channels.bare()),
                Map.entry(SENDER, Channels.bare()),
                Map.entry(SUBJECT, Channels.bare()),
                Map.entry(BODY, Channels.bare()),
                Map.entry(QUANTITY, Channels.bare()),
                Map.entry(PRODUCT_TEXT, Channels.bare()),
                Map.entry(PRODUCT_ID, Channels.bare()),
                Map.entry(PRODUCT_NAME, Channels.bare()),
                Map.entry(PRODUCT_PRICE, Channels.bare()),
                Map.entry(PRODUCT_STOCK, Channels.bare()),
                Map.entry(CHECKS, Channels.base(ArrayList::new)),
                Map.entry(GUARDIAN_STATUS, Channels.bare()),
                Map.entry(SALE_ID, Channels.bare()),
                Map.entry(SALE_PRODUCT_NAME, Channels.bare()),
                Map.entry(SALE_QUANTITY, Channels.bare()),
                Map.entry(UNIT_PRICE, Channels.bare()),
                Map.entry(SUBTOTAL, Channels.bare()),
                Map.entry(IVA, Channels.bare()),
                Map.entry(TOTAL, Channels.bare()),
                Map.entry(STATUS, Channels.bare()),
                Map.entry(ERROR, Channels.bare()),
                Map.entry(TRACE, Channels.base(ArrayList::new))
        );

        public EmailAgentState(Map<String, Object> initData) {
            super(initData);
        }

        public Long emailId() {
            return value(EMAIL_ID).map(v -> ((Number) v).longValue()).orElse(null);
        }

        public String source() {
            return value(SOURCE).map(String.class::cast).orElse("");
        }

        public String sender() {
            return value(SENDER).map(String.class::cast).orElse("");
        }

        public String subject() {
            return value(SUBJECT).map(String.class::cast).orElse("");
        }

        public String body() {
            return value(BODY).map(String.class::cast).orElse("");
        }

        public Integer quantity() {
            return value(QUANTITY).map(v -> ((Number) v).intValue()).orElse(null);
        }

        public String productText() {
            return value(PRODUCT_TEXT).map(String.class::cast).orElse("");
        }

        public Long productId() {
            return value(PRODUCT_ID).map(v -> ((Number) v).longValue()).orElse(null);
        }

        public String productName() {
            return value(PRODUCT_NAME).map(String.class::cast).orElse("");
        }

        public BigDecimal productPrice() {
            return value(PRODUCT_PRICE).map(BigDecimal.class::cast).orElse(null);
        }

        public Integer productStock() {
            return value(PRODUCT_STOCK).map(v -> ((Number) v).intValue()).orElse(null);
        }

        @SuppressWarnings("unchecked")
        public List<Map<String, String>> checks() {
            return value(CHECKS)
                    .map(v -> (List<Map<String, String>>) v)
                    .orElseGet(List::of);
        }

        public String guardianStatus() {
            return value(GUARDIAN_STATUS).map(String.class::cast).orElse("");
        }

        public Long saleId() {
            return value(SALE_ID).map(v -> ((Number) v).longValue()).orElse(null);
        }

        public String saleProductName() {
            return value(SALE_PRODUCT_NAME).map(String.class::cast).orElse("");
        }

        public Integer saleQuantity() {
            return value(SALE_QUANTITY).map(v -> ((Number) v).intValue()).orElse(0);
        }

        public BigDecimal unitPrice() {
            return value(UNIT_PRICE).map(BigDecimal.class::cast).orElse(BigDecimal.ZERO);
        }

        public BigDecimal subtotal() {
            return value(SUBTOTAL).map(BigDecimal.class::cast).orElse(BigDecimal.ZERO);
        }

        public BigDecimal iva() {
            return value(IVA).map(BigDecimal.class::cast).orElse(BigDecimal.ZERO);
        }

        public BigDecimal total() {
            return value(TOTAL).map(BigDecimal.class::cast).orElse(BigDecimal.ZERO);
        }

        public String status() {
            return value(STATUS).map(String.class::cast).orElse("");
        }

        public String error() {
            return value(ERROR).map(String.class::cast).orElse(null);
        }

        @SuppressWarnings("unchecked")
        public List<Map<String, String>> trace() {
            return value(TRACE)
                    .map(v -> (List<Map<String, String>>) v)
                    .orElseGet(List::of);
        }
    }
}
