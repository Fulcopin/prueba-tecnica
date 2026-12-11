# Arquitectura IA QPH — todo en Spring Boot

## Decisión final

El camino crítico vive en **Spring Boot**. No hay FastAPI, gateway Python ni
servicios Python en el runtime del QPH.

```
Angular QPH :4200
        │ JWT
        ▼
Spring Boot :8080
   ├── /api/auth               → login y JWT
   ├── /api/sales              → venta + stock (transacción/lock)
   ├── /api/emails             → bandeja, Gmail y agente
   ├── /api/emails/{id}/approve→ aprobación humana → venta
   ├── /api/orders             → órdenes, etapas y eventos
   ├── /mcp                    → servidor MCP de stock (JSON-RPC)
   ├── /api/ai/stock/ask       → asistente de stock
   ├── GroqClient              → Groq directo (usage)
   ├── GmailService            → Gmail API (refresh token)
   ├── EmailAgentService       → LangGraph4j
   ├── StockMcpService         → tools de solo lectura
   └── PostgreSQL              → products, sales, emails, guardian_logs
```

| Componente | Responsabilidad |
|---|---|
| **Angular QPH** | Listado, Nueva venta, Correo, Aprobación y MCP. Solo llama a Spring. |
| **Spring Boot** | JWT, ventas, stock, transacciones, concurrencia, correo, agentes y LLM. |
| **LangGraph4j** | Grafo de estados del agente de correo; solo propone. |
| **OrderService** | Órdenes con etapas 1–4 y bitácora `order_events`. |
| **StockMcpService** | Tools MCP de solo lectura: stock, disponibilidad, resumen. |
| **GroqClient** | `RestClient` contra Groq/xAI; sin gateway intermedio. |
| **GmailService** | Refresh token → access token, inbox y envío. |
| **PostgreSQL** | Fuente de verdad de productos, ventas y correos. |

## Historia de venta

| Requisito | Dónde vive |
|---|---|
| `POST /api/sales` con JWT, `productId`, `quantity` | `SaleController` + Spring Security |
| `quantity < 1` → 400 | Bean Validation + `GlobalExceptionHandler` |
| Producto inexistente → 404 | `ResourceNotFoundException` |
| Stock insuficiente → 409 y base sin cambios | `InsufficientStockException` + `@Transactional` |
| Fecha, producto, cantidad, precio unitario, subtotal, IVA 15 %, total | Entidad `Sale` con snapshot |
| `BigDecimal`, 2 decimales, `HALF_UP` | `SaleServiceImpl` |
| Venta + descuento en una transacción | `@Transactional` |
| Dos ventas simultáneas sin stock negativo | `PESSIMISTIC_WRITE` + `SELECT … FOR UPDATE` |
| Pantalla Angular “Nueva venta” | `/sales/new` |

Prueba de concurrencia realizada: 10 solicitudes simultáneas contra stock 5 →
5 respuestas `201` y 5 `409`, stock final 0, sin stock negativo.

## Correo en Spring + LangGraph4j

Dependencia:

```xml
<dependency>
  <groupId>org.bsc.langgraph4j</groupId>
  <artifactId>langgraph4j-core</artifactId>
  <version>1.9.13</version>
</dependency>
```

Grafo en `EmailAgentService`:

```
cargar → interpretar → resolver_producto → validar
                                      ├── block → rechazar → END
                                      └── ok    → solicitar_aprobacion → END
```

El agente **no crea la venta**. Deja el correo en
`pendiente_aprobacion`, guarda la propuesta (`agent_trace.preview`) y un
borrador de respuesta. Además crea una **orden** en etapa 2 y un evento
`PROPUESTA_VALIDADA` en `order_events`. La venta y el descuento de stock ocurren
solo cuando un humano llama a `POST /api/emails/{id}/approve` o
`POST /api/orders/{id}/approve`.

El estado guarda solo datos serializables (ids, textos, montos y listas). Las
entidades JPA se releen en cada nodo para no serializar proxies de Hibernate.

La aprobación mueve la orden `2 → 3 → 4`, registra `APROBADA` y
`VENTA_GENERADA`, y llama a `SaleService.create(...)` con la misma transacción,
lock y reglas que el endpoint REST. El rechazo registra `RECHAZADA` y no crea
venta.

### Respuesta con Groq

`ReplyComposerService` redacta la introducción del correo con Groq. Después se
agregan los datos exactos (producto, cantidad, precio, IVA, total) desde la BD.
El LLM no decide precios ni stock y no se le permite usar cifras monetarias.
Si Groq falla, se usa una plantilla y se registra `composer=template`.

La traza del correo guarda:

```json
{
  "composer": "groq",
  "composerModel": "qwen/qwen3.8-27b",
  "composerTokens": 116
}
```

### Endpoints

- `GET /api/emails`
- `GET /api/emails/config`
- `GET /api/emails/gmail/status`
- `POST /api/emails/sync?limit=10`
- `POST /api/emails/simulate`
- `POST /api/emails/{id}/process` → valida y deja pendiente
- `POST /api/emails/{id}/approve` → aprobación humana, crea la venta
- `POST /api/emails/{id}/reject` → rechazo humano, no crea venta
- `GET /api/orders?status=` → órdenes con eventos
- `GET /api/orders/{id}` → detalle y bitácora
- `POST /api/orders/{id}/approve` → aprobación desde la orden
- `POST /api/orders/{id}/reject` → rechazo desde la orden

### Comportamiento

- `source=simulated`: borrador y aprobación simulados; nunca sale a Internet.
- `source=gmail`: no se envía nada hasta la aprobación; luego usa Gmail API.
- Correo ya procesado o ya pendiente → `409`.
- Sin stock o producto no resuelto → `rechazado` con el motivo.

## MCP de stock (Spring)

`POST /mcp` implementa JSON-RPC 2.0 con:

- `initialize`
- `tools/list`
- `tools/call`

Tools de **solo lectura**:

| Tool | Función |
|---|---|
| `listar_productos` | Productos con id, nombre, precio y stock |
| `consultar_stock` | Stock/precio por `productId` |
| `verificar_disponibilidad` | ¿Alcanza el stock para `cantidad`? |
| `stock_bajo` | Productos con stock ≤ `umbral` |
| `resumen_stock` | Productos, unidades, stock bajo y valor |

El endpoint requiere JWT (el interceptor de Angular lo agrega). El agente usa
estas tools para leer stock; ninguna escribe ventas ni modifica inventario.

## Asistente de stock

`StockAssistantService` lee el producto con `ProductService`, arma el contexto
con stock/precio reales y la **cantidad que el usuario quiere vender**, y llama
a `GroqClient.ask(...)`. Devuelve `answer`, `model` y `usage` (tokens reales).
Nunca modifica stock.

El formulario envía `productId`, `quantity` y `question`; así el asistente
responde “sí alcanzan” o “faltan X unidades” sin volver a preguntar.

Configuración en `backend-qph/.env`:

```env
OPENAI_BASE_URL=https://api.groq.com/openai/v1
OPENAI_API_KEY=gsk_...
OPENAI_MODEL=qwen/qwen3.8-27b
OPENAI_MAX_TOKENS=400
```

Para xAI Grok:

```env
OPENAI_BASE_URL=https://api.x.ai/v1
OPENAI_API_KEY=xai-...
OPENAI_MODEL=grok-4
```

`application.properties` mantiene los placeholders y agrega:

```properties
spring.config.import=optional:file:./.env[.properties]
```

Así, si las variables no están exportadas, Spring carga `backend-qph/.env`.
Las variables del sistema tienen prioridad.

## Gmail / Google

`GmailService` implementa refresh token → access token, listado de no leídos y
envío con Gmail API.

El refresh token se regenera con el helper de PowerShell:

```powershell
.\scripts\gmail-oauth.ps1
```

Abre el consentimiento, recibe el callback en `http://localhost:8765/` y
actualiza `backend-qph/.env`. Luego reinicia Spring.

Esto es **Gmail OAuth**. No es Google Authenticator/TOTP ni login con Google;
esos no están implementados.

## Angular

| Ruta | Pantalla |
|---|---|
| `/products` | Listado + Asistente de stock + Nueva venta + Correo + MCP |
| `/sales/new` | Centro **Generar venta**: manual, desde correo, MCP y prueba de 2 ventas |
| `/emails` | Bandeja, simulación, sincronización Gmail, propuesta y **Aprobar venta** |
| `/orders` | Órdenes, etapas 1–4 y bitácora de eventos |
| `/mcp` | Catálogo de tools MCP y ejecución JSON-RPC |

La vista `/ai-ops` y los servicios Python se eliminaron. El correo es una
pantalla propia que consume `/api/emails`; la aprobación humana es explícita.

## Evidencia de pruebas

Sin variables exportadas en la shell (solo `backend-qph/.env`):

```text
GET  /api/emails/config → 200
{ "mode": "gmail", "gmail_configured": true }

POST /api/ai/stock/ask → 200
answer: "Quedan 5 unidades de stock disponible."
usage: prompt 121 + completion 10 = 131

POST /api/emails/simulate → 201
POST /api/emails/{id}/process → 200
status: pendiente_aprobacion
sale_id: null
stock: sin cambios
trace: cargar → interpretar → resolver_producto → validar → solicitar_aprobacion

POST /api/emails/{id}/approve → 200
status: respondido
sale_id: 55
reply_mode: simulado
stock: descontado

POST /api/emails/{id}/approve (duplicado) → 409
POST /api/orders/{id}/approve → 200
stage: 2 → 4
events: PROPUESTA_VALIDADA → APROBADA → VENTA_GENERADA
POST /api/mcp initialize/tools/list/tools/call → 200
```

También probado: 404 de producto, 403 sin JWT, rechazo por stock insuficiente,
rechazo humano sin venta y venta concurrente sin stock negativo.

## Notas

- `backend-qph/.env` no se versiona; `.env.example` documenta las variables.
- `seidor_sim/` y `escen/` quedan como proyectos de referencia, fuera del
  runtime del QPH.
- La ruta del proyecto contiene “Imágenes”; PostgreSQL usa la ruta corta 8.3
  desde los scripts por compatibilidad.
