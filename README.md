# Federated Catalog alimentado por Heimdall

Runtime del Federated Catalog (FC) de EDC 1.0.0 que rastrea agentes ds-protocol. Tiene dos extensiones:

- **El webhook** mantiene el `TargetNodeDirectory` a partir de los eventos de participantes de Heimdall: alta cuando
  Heimdall emite una credencial a un agente, baja cuando se revoca o se elimina.
- **El cliente GNAP** sustituye a DCP. Da al FC la identidad de un agente: clave, certificado, did:jwk y su propia
  wallet Fafnir. Al arrancar pide su credencial a Heimdall y, con cada agente que el webhook da de alta, negocia el
  token GNAP que el crawler envía en sus peticiones DSP.

```
Heimdall ──webhook firmado (X-Hub-Signature-256)──► FC :8383/webhook/participants/events
   ▲                                                 │ GET {base_url}/.well-known/dspace-version
   │ GNAP (cert) → OID4VCI                           ▼
   │ al arrancar                     edc_target_node_directory (PostgreSQL)
   │                                                 │ ParticipantLifecycleListener
   FC ─── wallet Fafnir (did:jwk, VC) ◄── OID4VP ────┤
                                                     ▼
                         GNAP: grant → presentación → callback → token  ──► edc_gnap_grant (PostgreSQL)
                                                     │
                                                     ▼  cada edc.catalog.cache.execution.period.seconds
                     CatalogCrawlerManager ──DSP, Authorization: Bearer <token GNAP>──► agentes
```

| Módulo | Contenido |
|---|---|
| `extensions/participant-webhook` | `ParticipantWebhookExtension`, `ParticipantWebhookController` (`POST /participants/events`), `ParticipantLifecycleListener` |
| `extensions/catalog-gui` | `CatalogGuiExtension`: sirve la consola web (gui/, metida en el jar) en `/` del contexto `gui` (:8080) |
| `extensions/gnap-client` | `GnapClientExtension`: identidad, `HttpSigSigner`, `GnapClient`, `FafnirWallet`, `GnapGrantService`, `GnapIdentityService`, callback (`POST /gnap/callback/{id}`), store en memoria o SQL |
| `launchers/federated-catalog` | `federatedcatalog-base-bom` + `federatedcatalog-feature-sql-bom` + `dsp-catalog-transform-2025` + Vault Hashicorp + las tres extensiones, `shadowJar` con `mergeServiceFiles()`; Dockerfile multi-stage (Node → Gradle → JRE) |
| `deployment/` | PostgreSQL, migraciones (`ghcr.io/eclipse-edc/controlplane-migrations:1.0.0`), Vault, wallet Fafnir del FC y configuración de ejemplo |
| `scripts/` | Stack local (Heimdall + dos agentes ds-protocol), identidad y arranque del FC, suscripción en Heimdall |
| `gui/` | Consola web del FC (React + `@eunomia/ui` de ds-protocol): participantes, su catálogo, datasets y políticas |

## Eventos

La extensión consume el formato real de Heimdall (`ymir-events`): tanto el envelope completo como sólo el payload,
con el tema en `X-Event-Topic`.

| Tema | Acción |
|---|---|
| `participants:registered`, `participants:updated` | Alta (upsert) si `participant_type` es `Agent` |
| `participants:trust_updated` | Alta si `trust_status` es `active`, baja en otro caso |
| `participants:revoked`, `participants:removed` | Baja de `participant_id` |
| `heimdall:vc_status:revoke`, `heimdall:vc_status:suspend` | Baja de `holder_did` |
| sobre el propio FC (su DID es `edc.participant.id`) | Se ignora: Heimdall también anuncia al FC cuando le emite su credencial |
| cualquier otro | 204 y una línea de log |

El nodo se escribe con estos campos:

- `name = id = counterPartyId = DID`.
- `url`: el endpoint DSP 2025-1 que el agente anuncia en `/.well-known/dspace-version`.
- `participantContextId`: el del FC.
- `supportedProtocols = ["dataspace-protocol-http:2025-1"]`.

Después de cada alta o baja se avisa al `ParticipantLifecycleListener`, que es el cliente GNAP.

Respuestas (Heimdall reintenta cualquier respuesta no 2xx):

| Código | Caso |
|---|---|
| 204 | Aplicado o ignorado |
| 401 | Firma ausente o inválida; no toca el directorio |
| 400 | Evento mal formado |
| 422 | URL no `https` |
| 502 | No se pudo resolver el endpoint DSP |
| 503 | Secreto ausente en el Vault |

## Cliente GNAP

Los agentes ds-protocol sólo dejan pasar a `/dsp/current/catalog/request` peticiones con
`Authorization: Bearer <token>`, donde el token lo han emitido ellos por GNAP4DS. El FC los consigue como un agente
más. La firma y los formatos están copiados de ds-protocol y ymir, y se comprueban en los tests contra una petición
real de un agente capturada (`agent-signed-request.json`).

1. **Identidad.** `scripts/fc-identity.sh` genera una vez una clave RSA y un certificado autofirmado con la misma
   forma que los de los agentes, y calcula su did:jwk en `.run/identity/did`. El seed del Vault los guarda como
   `fc-gnap-private-key` y `fc-gnap-certificate`. `edc.participant.id` es ese did:jwk.
2. **Wallet.** `fc-wallet` en `deployment/docker-compose.yaml` usa la misma imagen Fafnir v0.5.0 que los agentes.
   Al arrancar, el FC registra en ella la clave y la did:jwk (`/keys/new`, `/dids/new`) si está vacía.
3. **Alta en Heimdall.** Si la wallet no tiene una `DataSpaceParticipant` válida, el FC la pide a
   `{authority}/api/v1/gate/access` sólo con el certificado (`start: [""]`). Heimdall la aprueba al momento
   (`is_cert_allowed` y `auto_approve_cert`, confianza Light) y la wallet canjea la oferta por OID4VCI.
4. **Grant con cada agente.** El grant se lanza cuando el webhook da de alta al agente, o cuando el crawler pide un
   token que no hay:
   1. El FC pide acceso a `{base}/api/v1/gate/access` (o al `AuthorizationServer` del documento DID), para
      `https://w3id.org/gnap4ds/dataset` en `{dsp}/catalog/datasets`, igual que `AccessNeed::Catalog`. Usa
      interacción `oid4vp` con aviso de vuelta (`push`).
   2. La wallet presenta la credencial.
   3. El agente envía `interact_ref` y `hash` al callback.
   4. El FC comprueba el hash, continúa la petición firmada con `GNAP <token de continuación>` y guarda el token
      (1 h) y el token de gestión (7 días).
5. **Uso.** `GnapIdentityService` da al dispatcher DSP `Bearer <token>` para la audiencia, que es el DID del agente.
   Si el token caduca en menos de `edc.catalog.gnap.token.refresh-margin` segundos, lo renueva con el token de
   gestión. Si eso falla, arranca un grant nuevo: esa ronda del crawler falla y la siguiente ya tiene token.
6. **Baja.** Revoca el token (`DELETE` firmado al URI de gestión) y borra el grant.

Los grants viven en `edc_gnap_grant`. La extensión crea la tabla con `CREATE TABLE IF NOT EXISTS`, porque la imagen
de migraciones de EDC no la conoce. Las escrituras son condicionales, con una columna `version`: con varias
réplicas, sólo una ejecuta cada grant y las demás usan el token compartido.

## Configuración

Ejemplo completo en [`deployment/config/federated-catalog.properties`](deployment/config/federated-catalog.properties).

| Propiedad | Por defecto | |
|---|---|---|
| `web.http.webhook.port` / `web.http.webhook.path` | `8383` / `/webhook` | Contexto web propio, sin `auth.type`: no aplica la `x-api-key` de la Management API. Sirve el webhook y el callback GNAP |
| `edc.catalog.webhook.secret.alias` | (obligatoria) | Alias en el Vault del secreto HMAC compartido con la suscripción de Heimdall |
| `edc.catalog.webhook.dsp.https.required` | `true` | Rechaza agentes cuya base URL o endpoint DSP no sea `https` (`false` sólo en local) |
| `edc.participant.id` | | did:jwk de la clave GNAP (lo pone `scripts/run.sh`) |
| `edc.participant.context.id`, si no `edc.participant.id` | | Contexto en el que se escriben los nodos (el que rastrea el crawler) |
| `edc.catalog.gnap.private-key.alias` / `edc.catalog.gnap.certificate.alias` | (obligatorias) | Clave PKCS#8 y certificado PEM en el Vault |
| `edc.catalog.gnap.wallet.url` | `http://127.0.0.1:7003` | API de la wallet Fafnir del FC |
| `edc.catalog.gnap.callback.url` | `http://127.0.0.1:8383/webhook/gnap/callback` | URL pública del callback, tal como la alcanzan los agentes |
| `edc.catalog.gnap.authority.url` | (sin alta) | Heimdall; si está, el FC le pide su credencial al arrancar |
| `edc.catalog.gnap.authority.vc-configuration` / `vc-type` | `DataSpaceParticipant_jwt_vc_json` / `DataSpaceParticipant` | Credencial que se pide / que hace innecesario pedirla |
| `edc.catalog.gnap.class-id` | `FederatedCatalog` | `class_id` del cliente GNAP; es el nick con el que lo ven los agentes |
| `edc.catalog.gnap.token.refresh-margin` / `edc.catalog.gnap.grant.retry` | `60` / `120` | Segundos antes de caducar para renovar / tras los que un grant sin terminar se reintenta |
| `web.http.gui.port` / `web.http.gui.path` | `8080` / `/` | Contexto de la consola web, sin autenticación |
| `edc.catalog.gui.management.url` | `http://127.0.0.1:{web.http.management.port}{web.http.management.path}` | Management API de la que la consola lee la caché, con `web.http.management.auth.key` (o `.key.alias` en el Vault) |
| `edc.catalog.gui.authority.url` | `edc.catalog.gnap.authority.url` | Heimdall, para los nombres de los participantes |
| `edc.feature.persistence=postgres` | | Necesaria: sin ella no se carga el directorio SQL del BOM y los grants quedan en memoria |

## Puesta en marcha local

Requiere Docker, JDK ≥ 17 (`JAVA_HOME`; si no apunta a uno, `scripts/run.sh` busca uno instalado), Node 22, Rust,
`jq` y los checkouts de Heimdall y ds-protocol (`HEIMDALL_DIR`, `DS_PROTOCOL_DIR`, por defecto en `~/Desktop`).

| Script | Qué hace |
|---|---|
| `scripts/run.sh` | El FC como se distribuye: construye la consola y el jar, levanta PostgreSQL + migraciones, Vault y la wallet (:7003), arranca el FC en el host con la consola en :8080 y, si Heimdall responde, suscribe el webhook. `--skip-gui` no reconstruye la consola; `--stop` para el FC |
| `scripts/run-dev.sh` | Sesión de desarrollo: Heimdall y los dos agentes (`dev-stack.sh`), el FC (`run.sh --skip-gui`) y Vite con recarga en caliente en :5180, en primer plano. Ctrl-C para Vite y el FC; Heimdall, los agentes y los contenedores siguen. `--no-stack` si ya están arrancados |
| `scripts/dev-stack.sh` | Heimdall :1500, proveedor :1200, consumidor :1100. `--stop` para los tres binarios |
| `scripts/subscribe-heimdall.sh` | Suscribe el webhook a `participants:*` y `heimdall:vc_status:*` (idempotente) |
| `scripts/fc-identity.sh` | Crea una vez la identidad del FC en `.run/identity` |

El secreto del webhook es `HEIMDALL_WEBHOOK_SECRET` o, si no está, el de `.run/webhook-secret`, que `run.sh` crea la
primera vez. Para empezar desde cero:

```bash
scripts/run-dev.sh                                               # o: scripts/dev-stack.sh && scripts/run.sh
~/Desktop/ds-protocol/scripts/onboarding/auto-onboarding-dev.sh  # en otra terminal
```

Si un agente ya tenía credencial, el script de onboarding se la salta y Heimdall no emite evento. Pídela de nuevo
con `POST {agente}/api/v1/vc-request/beg`; Heimdall emite entonces `participants:updated`, el FC da de alta al
agente y negocia su grant. Se puede ver con:

```bash
curl -X POST http://127.0.0.1:8181/api/management/v4/catalogs/request -H 'x-api-key: change-me-management-key' \
  -H 'content-type: application/json' -d '{"@context":{"@vocab":"https://w3id.org/edc/v0.0.1/ns/"},"@type":"QuerySpec"}'
docker exec fc-db psql -U catalog -d federated_catalog -c 'select peer_id, state, version from edc_gnap_grant'
```

`scripts/dev-stack.sh` añade a las wallets Fafnir de los agentes la clave privada que necesitan para pedir
credenciales (`deployment/dev-overrides/fafnir-agent-key.yaml`); el compose dev de ds-protocol no la monta.

En Docker: `docker compose -f deployment/docker-compose.yaml --profile catalog up` tras `scripts/fc-identity.sh`.
La imagen se construye entera desde el Dockerfile (consola, jar y JRE), igual que en CI. Sólo sirve cuando el FC alcanza a
Heimdall y a los agentes en las mismas URLs con las que ellos se anuncian. Las firmas GNAP cubren la URL exacta:
desde un contenedor, `http://127.0.0.1:1500` no es Heimdall y `host.docker.internal` no coincide con la URL que
verifica Heimdall. Con el stack de desarrollo, el FC va en el host.

Tests: `./gradlew test` (unitarios) y `./gradlew test -PincludeIntegration` (añade PostgreSQL con Testcontainers:
el directorio con el esquema de la imagen de migraciones oficial y el store de grants).

## Consola web (`gui/`)

Copia la ventana *Catalog Browser* de la consola de ds-protocol con los mismos componentes, escala tipográfica y
rutas. Usa la misma `@eunomia/ui` que ds-protocol (`gui/vendor/eunomia-ui-0.3.1-local.3.tgz`, copiada de
`ds-protocol/gui/vendor`): a diferencia de la 0.3.0 de ymir, trae `AdminWorkspace` y `admin.css`, la escala
compacta de la consola (11 px metadatos, 12 px texto, 13 px secciones, 18 px títulos). Las tarjetas de ofertas son
un port de `PolicyCard`, `OdrlRulesView` y `PolicyDetailDialog` de ds-protocol, sin el vocabulario que allí se carga
del agente: los términos de paquetes con namespace desconocido se muestran por su último segmento.

| Ruta | Contenido |
|---|---|
| `/catalog` | Participantes de Heimdall con su catálogo en caché: búsqueda por nombre, URL o DID y filtro rastreado / sin rastrear |
| `/catalog/participant/{did}` | Catálogo de un participante: datasets, políticas de todos sus datasets, data services y el catálogo DSP en JSON-LD |
| `/catalog/participant/{did}/dataset/{id}` | Dataset: metadatos DCAT, ofertas ODRL (reglas y JSON) y distribuciones con su endpoint |
| `/datasets?participant={did}` | Todos los datasets, filtrables por participante y texto, en tarjetas o tabla |

Lee dos fuentes y las cruza por DID: la caché del FC (`POST /api/management/v4/catalogs/request`) y la lista de
participantes de Heimdall (`GET /.well-known/federated-catalog`), que da los nombres. Refresca cada 30 s. El FC no
aparece en la lista (su DID se lee de `.run/identity/did`).

**Embebida en el FC.** `extensions/catalog-gui` sirve el build de `gui/` (que Gradle mete en el jar bajo
`catalog-gui/`) en la raíz del contexto `gui`, `http://<fc>:8080/`. Las rutas de la SPA reciben `index.html`. La
consola sólo hace tres llamadas, que el mismo contexto resuelve:

| Ruta | Qué hace |
|---|---|
| `POST /fc/v4/catalogs/request` | La reenvía a la Management API con su clave; el navegador no la ve. No es un proxy de la Management API: sólo pasa esta petición |
| `GET /authority/.well-known/federated-catalog` | La pide a Heimdall (`edc.catalog.gui.authority.url`) |
| `GET /gui-config.json` | El DID del FC (`edc.participant.id`), que la consola deja fuera de la lista |

El contexto no tiene autenticación: enseña la caché, sólo lectura, a quien llegue al puerto. Mantenlo en red privada o
detrás de un proxy que autentique.

```bash
(cd gui && npm ci && npm run build) && ./gradlew :launchers:federated-catalog:shadowJar   # jar con consola
```

Sin `gui/dist` el jar se construye igual, sin consola, y `:8080/` responde que falta.

**En desarrollo**, con recarga en caliente: `cd gui && npm install && npm run dev` (http://127.0.0.1:5180). Vite hace
de proxy de las mismas tres rutas. Variables: `FC_MANAGEMENT_URL` (`http://127.0.0.1:8181`), `FC_MANAGEMENT_KEY`
(`change-me-management-key`), `AUTHORITY_URL` (`http://127.0.0.1:1500`) y `FC_PARTICIPANT_ID` (por defecto,
`.run/identity/did`).

## CI y contenedor

| Workflow | Cuándo | Qué hace |
|---|---|---|
| `.github/workflows/ci.yml` | Cada push y pull request | Construye la consola (`npm ci`, typecheck, build) y, con ella, `./gradlew build -PincludeIntegration` (tests unitarios y de PostgreSQL con Testcontainers). Comprueba que el jar lleva la consola y lo deja como artefacto |
| `.github/workflows/container.yml` | Push a `main`, tags `v*`, pull requests | Construye `launchers/federated-catalog/Dockerfile`. Salvo en pull requests, la publica en `ghcr.io/eunomiaupm/edc_eunomia_federated_catalog` con tags de rama, `sha-…`, versión y `latest` |

```bash
docker run --rm -p 8080:8080 -p 8181:8181 -p 8383:8383 \
  -v $PWD/deployment/config/federated-catalog.properties:/app/federated-catalog.properties:ro \
  -e EDC_FS_CONFIG=/app/federated-catalog.properties ghcr.io/eunomiaupm/edc_eunomia_federated_catalog:latest
```

Además necesita PostgreSQL, Vault y la wallet; `deployment/docker-compose.yaml` tiene las variables que los conectan.

## Limitaciones conocidas

- Sólo rastreo: el FC no sirve DSP, así que `verifyJwtToken` rechaza todo.
- La consola web no tiene login (ver arriba).
- Los tokens GNAP se guardan en claro en `edc_gnap_grant`, como hacen los agentes en su base de datos.
- El alta en Heimdall usa sólo el certificado: hace falta `auto_approve_cert`. Con confianza Strict, el certificado
  autofirmado no vale y hay que usar uno cualificado.
- Varias réplicas que arrancan a la vez con la wallet vacía piden la credencial cada una (queda más de una VC en la
  wallet; es inocuo).
- Los eventos no traen marca de orden aplicada: un alta retrasada que llegue después de una baja vuelve a dar de alta.
- `heimdall:vc_status:reinstate` se ignora (no trae `base_url`): el agente vuelve al directorio con su siguiente
  emisión de credencial.
- Al dar de baja un nodo, su catálogo sigue en la caché hasta dos periodos de rastreo.
