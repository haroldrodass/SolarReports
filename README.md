# ☀️ SolarReports

Sistema global de reportes de jugadores para **Paper** y redes **BungeeCord / Velocity**, con interfaces gráficas limpias para el staff, soporte nativo para cabezas no-premium mediante **SkinsRestorer v15**, sistema multi-idioma (**ES / EN / PT / FR**), persistencia asíncrona (**SQLite / MySQL** con **HikariCP**) e integración dual con **Discord** (**Webhook** o **Bot interactivo con JDA 5**).

---

## 📋 Tabla de Contenidos

- [Características Principales](#-características-principales)
- [Requisitos y Dependencias](#-requisitos-y-dependencias)
- [Instalación y Compilación](#-instalación-y-compilación)
- [Comandos y Uso](#-comandos-y-uso)
- [Permisos](#-permisos)
- [Interfaces Gráficas (GUIs)](#-interfaces-gráficas-guis)
- [Prioridades, Escalado y Clasificación](#-prioridades-escalado-y-clasificación)
- [Integración Cross-Server (BungeeCord / Velocity)](#-integración-cross-server-bungeecord--velocity)
- [Integración con Discord](#-integración-con-discord)
- [Soporte de Skins (SkinsRestorer v15)](#-soporte-de-skins-skinsrestorer-v15)
- [Sistema Multi-Idioma (i18n)](#-sistema-multi-idioma-i18n)
- [Base de Datos](#-base-de-datos)
- [Configuración (`config.yml`)](#-configuración-configyml)
- [Arquitectura del Proyecto](#-arquitectura-del-proyecto)

---

## ✨ Características Principales

- **Panel de Moderación completo en GUI (5 menús):**
  - **Cola principal con vista dual:** alterna con un clic entre **Vista de Jugadores (Cabezas)** (agrupada por jugador reportado) y **Vista de Libros** (todos los reportes individuales).
  - **Gestión de Usuario:** resumen del jugador, historial completo en libros, teletransporte directo/cross-server, inspección del último reporte y resolución masiva (*Resolver Todos*).
  - **Detalle del Reporte:** reclamar/atender, cambiar estado (`OPEN`, `WAITING`, `IN_PROGRESS`, `DONE`, `ARCHIVED`), cambiar prioridad, teletransportarse, añadir/leer comentarios internos y eliminar.
  - **Menú de Cierre con Motivo:** presets (*Verificado / Sancionado*, *Reporte Falso*, *Evidencia Insuficiente*) o motivo personalizado desde el chat.
- **Ordenamiento y Filtros Avanzados:**
  - Ordena por **Más recientes**, **Más antiguos**, **Prioridad** o **Más reportes en 24h**.
  - Filtra por **Tipo de Ofensa** (`CHEATING`, `TOXICITY`, `SPAM`, `GRIEFING`, `SCAMMING`, `EXPLOITING`, `OTHER`).
  - Filtra por **Estado / Cola** (`COLA ACTIVA`, `OPEN`, `WAITING`, `IN_PROGRESS`, `DONE`, `ARCHIVED`, `TODOS`).
- **Alertas Interactivas en Tiempo Real:**
  - Notificaciones en chat para el staff con *tooltip* (hover) detallado y clic directo para abrir `/report inspect <id>`.
  - Notificaciones configurables por miembro del staff (`/report toggle` o botón en la GUI) persistidas en base de datos.
  - Sonidos configurables para nuevos reportes, clics en GUI, cambios de estado y errores.
- **Prioridades y Escalado Automático:**
  - Asignación automática de prioridad según permisos del reportador (`solarreports.priority.*`).
  - Escalado automático a `HIGH` o `URGENT` según la cantidad de reportes recibidos por un jugador en las últimas 24 horas.
- **Clasificación Automática de Ofensas:**
  - Detecta automáticamente la categoría de la infracción mediante palabras clave configurables en `config.yml`.
- **Protecciones Anti-Abuso:**
  - Cooldown configurable entre reportes.
  - Protección contra reportes duplicados al mismo jugador dentro de una ventana de tiempo.
  - Validación de longitud mínima y máxima de razón.
  - Protección opcional para evitar auto-reportes y reportes hacia jugadores con `solarreports.bypass`.
  - Soporte opcional para reportar jugadores desconectados (en caché local o conectados en otro servidor de la red).
- **Red Global (BungeeCord / Velocity):**
  - Detección automática del nombre del servidor (`GetServer`).
  - Sincronización periódica de la lista global de jugadores conectados (`PlayerList ALL`) para autocompletado de `/report` y `/report history`.
  - Difusión instantánea de nuevos reportes y cambios de estado a todo el staff de la red.
  - Teletransporte cross-server automático al servidor y ubicación del jugador reportado.
- **Integración con Discord:**
  - **Modo Webhook:** embeds enriquecidos sin necesidad de configurar un bot.
  - **Modo Bot Interactivo (JDA 5):** embeds actualizados en tiempo real con botones localizados (*En Espera*, *En Progreso*, *Cerrar*, *Archivar*, *Eliminar*) y restricción opcional por rol de staff.
- **Cabezas de Jugadores (Online y No-Premium):**
  - Integración asíncrona con **SkinsRestorer v15** y respaldo con la API de perfiles de Paper, además de caché en memoria de 15 minutos para abrir las GUIs sin lag.
- **Multi-Idioma Nativo (ES, EN, PT, FR):**
  - Detección automática del idioma del cliente de Minecraft.
  - Selector de idioma en un clic desde la GUI o con `/report lang <idioma>`.
  - Soporta códigos de color legacy (`&c&l`, `&#FF5555`) y **MiniMessage** (`<red><bold>`, `<gradient:...>`).
  - Permite silenciar cualquier mensaje dejándolo vacío (`""`).
- **22 Feature Toggles granulares:**
  - Activa o desactiva prácticamente cualquier funcionalidad desde la sección `features:` de `config.yml`.

---

## 📦 Requisitos y Dependencias

| Componente | Versión / Detalle |
| --- | --- |
| **Java** | Java 25 |
| **Servidor** | Paper `26.3+` (API `26.3`) |
| **Compilación** | Apache Maven |
| **Proxy (Opcional)** | BungeeCord o Velocity (con `bungee-plugin-message-channel` habilitado) |
| **Skins (Opcional)** | SkinsRestorer `15.12.6+` (`softdepend`) |

### Librerías gestionadas en tiempo de ejecución (`plugin.yml`)

Paper descarga y carga automáticamente estas dependencias sin inflar el `.jar`:

- `com.zaxxer:HikariCP:6.2.1`
- `org.xerial:sqlite-jdbc:3.47.2.0`
- `com.mysql:mysql-connector-j:9.1.0`
- `net.dv8tion:JDA:5.0.1`

---

## 🚀 Instalación y Compilación

### Compilar desde el código fuente

```bash
git clone https://github.com/haroldrodass/SolarReports.git
cd SolarReports
mvn clean package
```

El archivo compilado se generará en `target/SolarReports-1.0.0.jar`.

### Despliegue en el servidor

1. Copia `SolarReports-1.0.0.jar` en la carpeta `plugins/` de cada servidor Paper.
2. Inicia el servidor una vez para generar `plugins/SolarReports/config.yml` y `plugins/SolarReports/messages/{es,en,pt,fr}.yml`.
3. Configura el almacenamiento:
   - **Servidor único:** deja `storage.type: "SQLITE"` (valor por defecto).
   - **Red BungeeCord / Velocity:** configura `storage.type: "MYSQL"` apuntando a la misma base de datos en todos los servidores y activa `bungee.enabled: true`.
4. (Opcional) Configura tu Webhook o Bot de Discord en `config.yml`.
5. Aplica los cambios con `/report reload` o reiniciando el servidor.

---

## 💬 Comandos y Uso

Comando principal: `/report` — Aliases: `/reports`, `/rep`

| Comando | Descripción | Permiso |
| --- | --- | --- |
| `/report <jugador> <razón>` | Envía un reporte contra un jugador (local, en otro servidor de la red o en caché offline). | `solarreports.report` |
| `/report` | Abre la GUI principal de la cola de reportes (si es staff); muestra el uso a jugadores normales. | `solarreports.staff` |
| `/report inspect <id>` | Abre directamente la GUI de detalle del reporte `#<id>` (también se ejecuta al hacer clic en una alerta del chat). | `solarreports.staff` |
| `/report history <jugador>` | Abre la GUI de gestión e historial de reportes del jugador indicado. | `solarreports.staff` |
| `/report toggle` | Activa o desactiva las notificaciones de reportes en chat para el staff. | `solarreports.toggle` |
| `/report lang <es\|en\|pt\|fr>` | Cambia tu idioma personal en mensajes y GUIs (también admite `/report language`). | *(Sin permiso especial)* |
| `/report reload` | Recarga `config.yml`, archivos de idioma, formato de fechas y servicio de Discord. | `solarreports.admin` |

### Autocompletado (Tab-Complete)

- **1er argumento:** sugiere subcomandos disponibles según permisos (`toggle`, `history`, `reload`, `lang`), jugadores conectados localmente y jugadores conectados en toda la red BungeeCord.
- **2do argumento:** sugiere idiomas (`es`, `en`, `pt`, `fr`) para `lang`, jugadores locales/globales para `history`, o razones predefinidas (`reports.preset-reasons`) al reportar.

---

## 🔐 Permisos

| Permiso | Descripción | Por defecto |
| --- | --- | --- |
| `solarreports.report` | Permite a los jugadores enviar reportes. | `true` |
| `solarreports.staff` | Permite abrir la GUI de reportes, inspeccionar reportes y consultar historiales. | `op` |
| `solarreports.notify` | Permite recibir alertas en tiempo real de nuevos reportes y cambios de estado. | `op` |
| `solarreports.toggle` | Permite activar/desactivar notificaciones propias. | `op` |
| `solarreports.manage` | Permite reclamar reportes, cambiar estado/prioridad, cerrar reportes, resolver en masa y añadir comentarios. | `op` |
| `solarreports.delete` | Permite eliminar reportes permanentemente. | `op` |
| `solarreports.teleport` | Permite teletransportarse al jugador reportado (local o cross-server). | `op` |
| `solarreports.bypass` | Ignora cooldown y protección de duplicados; además protege de ser reportado si `protect-bypass-players: true`. | `op` |
| `solarreports.admin` | Permite recargar la configuración y reportar a jugadores protegidos. | `op` |
| `solarreports.priority.low` | Asigna prioridad `LOW` a los reportes enviados por este jugador. | `false` |
| `solarreports.priority.normal` | Asigna prioridad `NORMAL` a los reportes enviados por este jugador. | `false` |
| `solarreports.priority.high` | Asigna prioridad `HIGH` a los reportes enviados por este jugador (ej. VIP / Media). | `false` |
| `solarreports.priority.urgent` | Asigna prioridad `URGENT` a los reportes enviados por este jugador. | `false` |
| `solarreports.*` | Otorga todos los permisos administrativos y de uso de SolarReports. | `op` |

---

## 🖥️ Interfaces Gráficas (GUIs)

El sistema implementa 5 inventarios interactivos con estado de vista recordado por sesión y paginación de 36 elementos por página:

### 1. Cola Principal de Reportes (`54 slots`)

**Barra superior:**
- **Slot 0 (`Reloj`):** Cambiar orden (`Más recientes` → `Más antiguos` → `Prioridad` → `Más reportes 24h`).
- **Slot 1 (`Tolva`):** Filtrar por tipo de ofensa (`TODAS`, `CHEATING`, `TOXICITY`, `SPAM`, `GRIEFING`, `SCAMMING`, `EXPLOITING`, `OTHER`).
- **Slot 2 (`Catalejo`):** Filtrar por estado (`COLA ACTIVA`, `OPEN`, `WAITING`, `IN_PROGRESS`, `DONE`, `ARCHIVED`, `TODOS`).
- **Slot 4 (`Estrella del Nether`):** Resumen global (abiertos, en progreso, últimas 24h) y botón de refresco.
- **Slot 7 (`Patrón de Globo`):** Cambio rápido de idioma (`ES → EN → PT → FR`).
- **Slot 8 (`Tinte Verde / Gris`):** Activar/desactivar alertas de chat.

**Barra inferior:**
- **Slot 45 / 53 (`Flechas`):** Página anterior / siguiente.
- **Slot 49 (`Libro / Cabeza`):** Alternar entre **Vista de Jugadores (Cabezas)** y **Vista de Libros**.

**Interacciones:**
- En **Vista de Jugadores (Cabezas):**
  - *Clic Izquierdo:* abrir **Gestión del Jugador**.
  - *Clic Derecho:* abrir **Historial de Reportes (Libros)** del jugador.
- En **Vista de Libros:**
  - *Clic Izquierdo:* abrir **Detalle del Reporte**.
  - *Clic Central:* avanzar al siguiente estado (abre el menú de cierre si pasa a `DONE`).
  - *Clic Derecho:* eliminar reporte (`solarreports.delete`).

### 2. Gestión de Usuario (`45 slots`)
- **Slot 13:** Cabeza del jugador con conteo 24h, abiertos/totales, último servidor y razones recientes.
- **Slot 20 (`Perla de Ender`):** Teletransportarse o conectarse vía BungeeCord al servidor del jugador.
- **Slot 22 (`Libro`):** Ver historial completo de reportes (abiertos y cerrados).
- **Slot 24 (`Hormigón Verde`):** *Resolver Todos* — marca todos los reportes activos del jugador como `DONE`.
- **Slot 31 (`Libro y Pluma`):** Acceso rápido al último reporte del jugador.
- **Slot 36 (`Flecha`):** Volver a la cola principal.

### 3. Historial del Jugador como Libros (`54 slots`)
- Muestra hasta 250 reportes del jugador ordenados por fecha descendente, con paginación y las mismas acciones rápidas por libro.

### 4. Detalle del Reporte (`45 slots`)
- **Slot 13:** Cabeza del jugador con metadatos completos del reporte.
- **Slot 19 (`Etiqueta`):** Reclamar / Atender (asigna al staff como encargado y cambia a `IN_PROGRESS`).
- **Slot 20 (`Tinte Naranja`):** Marcar `WAITING`.
- **Slot 21 (`Tinte Amarillo`):** Marcar `IN_PROGRESS`.
- **Slot 22 (`Tinte Verde`):** Cerrar reporte (abre el menú de motivo de cierre si `close-reasons: true`).
- **Slot 23 (`Cofre`):** Marcar `ARCHIVED`.
- **Slot 24 (`Perla de Ender`):** Teletransportar / conectar al jugador reportado.
- **Slot 25 (`Barrera`):** Eliminar reporte permanentemente.
- **Slot 29 (`Polvo de Blaze`):** Cambiar prioridad (`LOW → NORMAL → HIGH → URGENT`).
- **Slot 31 (`Pluma`):** Añadir comentario interno escribiendo en el chat (escribe `cancel` para cancelar; máx. 400 caracteres).
- **Slot 33 (`Libro Escrito`):** Leer lista cronológica de comentarios internos del staff.

### 5. Menú de Cierre con Motivo (`27 slots`)
- **Slot 10:** `Verificado / Sancionado`
- **Slot 12:** `Reporte Falso`
- **Slot 14:** `Evidencia Insuficiente`
- **Slot 16:** `Motivo Personalizado` (solicita el motivo por chat; escribe `cancel` para cancelar; máx. 200 caracteres).

---

## 🎯 Prioridades, Escalado y Clasificación

### Niveles de Prioridad
- `LOW` (peso 1)
- `NORMAL` (peso 2)
- `HIGH` (peso 3)
- `URGENT` (peso 4)

Al crearse un reporte, su prioridad final es el máximo entre:
1. La prioridad asignada por permiso del reportador (`solarreports.priority.urgent`, `.high`, `.low`, `.normal`) o `reports.priority.default`.
2. La prioridad escalada según el total de reportes contra ese jugador en las últimas 24 horas (`high-threshold: 3`, `urgent-threshold: 5`).

### Clasificación de Ofensas
La razón escrita se analiza automáticamente contra las listas de palabras clave definidas en `reports.offense-categories`:
- `CHEATING`, `TOXICITY`, `SPAM`, `GRIEFING`, `SCAMMING`, `EXPLOITING` y respaldo `OTHER`.

---

## 🌐 Integración Cross-Server (BungeeCord / Velocity)

`BungeeBridge` utiliza el canal estándar `BungeeCord` y el subcanal personalizado `SolarReports`:

- **`GetServer`:** detecta automáticamente el nombre real del servidor en la red (reemplazando el valor fallback `server-name`).
- **`PlayerList ALL`:** refresca cada 10 segundos (`200 ticks`) la lista global de jugadores conectados.
- **`Forward` → `NEW_REPORT`:** notifica en tiempo real al staff conectado en otros servidores.
- **`Forward` → `STATUS_UPDATE`:** sincroniza los avisos de cambio de estado en toda la red.
- **`Forward` → `PENDING_TP` + `Connect`:** envía al miembro del staff al servidor objetivo y, al llegar, lo teletransporta automáticamente a la ubicación del jugador reportado (expira tras 20 segundos si no llega).

---

## 🤖 Integración con Discord

Configurable en la sección `discord:` de `config.yml`, con idioma independiente (`discord.language`):

1. **Modo Webhook (`discord.webhook.enabled: true`):**
   - Envía embeds enriquecidos de forma asíncrona mediante `java.net.http.HttpClient`.
   - Incluye avatar del jugador (`mc-heads.net`), color según estado, reportador, reportado, servidor, prioridad, tipo de ofensa, conteo 24h, estado y razón.
2. **Modo Bot Interactivo con JDA 5 (`discord.bot.enabled: true`):**
   - Publica embeds y guarda el `discord_message_id` en la base de datos.
   - Actualiza automáticamente el embed cuando cambia el estado, la prioridad, los comentarios o el motivo de cierre desde Minecraft, y elimina el mensaje si se borra el reporte.
   - Botones interactivos opcionales (`buttons-enabled: true`): **En Espera**, **En Progreso**, **Cerrar (Verificado)**, **Archivar** y **Eliminar**.
   - Restricción opcional por ID de rol (`staff-role-id`) para controlar quién puede pulsar los botones en Discord.
   - Las acciones ejecutadas desde Discord notifican al staff conectado en Minecraft y se propagan vía BungeeCord.

---

## 🧑‍🎨 Soporte de Skins (SkinsRestorer v15)

`SkinService` resuelve las texturas de las cabezas sin bloquear el hilo principal:

1. **Ruta rápida (jugador conectado):** copia directamente el `PlayerProfile` activo del jugador (incluyendo texturas ya aplicadas por SkinsRestorer).
2. **Caché en memoria:** almacena las texturas resueltas durante **15 minutos**.
3. **Resolución asíncrona:**
   - Si **SkinsRestorer v15** está presente y `features.skinsrestorer: true`, consulta `getPlayerStorage().getSkinForPlayer(...)`, `getSkinOfPlayer(...)` y `getSkinStorage().findSkinData(...)`.
   - Como respaldo para cuentas premium, completa el perfil con `PlayerProfile#complete(true)` de Paper.
   - Cuando termina, actualiza automáticamente el slot correspondiente si la GUI sigue abierta.

---

## 🌍 Sistema Multi-Idioma (i18n)

Idiomas incluidos en `src/main/resources/messages/`:
- `es.yml` — Español (por defecto)
- `en.yml` — English
- `pt.yml` — Português
- `fr.yml` — Français

**Resolución de idioma por jugador:**
1. Preferencia manual guardada del jugador (si `features.language-selector: true`).
2. Idioma del cliente de Minecraft (si `language.auto-detect-client: true` y coincide con `es/en/pt/fr`).
3. Idioma por defecto configurado en `language.default`.

**Formato de texto:**
- Convierte automáticamente códigos legacy (`&0`-`&f`, `&k`-`&r`, `&#RRGGBB`) a etiquetas **MiniMessage**, permitiendo mezclar ambos formatos libremente.
- Dejar cualquier cadena vacía (`""`) omite el envío de ese mensaje.

---

## 🗄️ Base de Datos

Gestionada por `StorageManager` usando **HikariCP** y un pool dedicado de 4 hilos (`SolarReports-DB`) con `CompletableFuture`.

### Motores soportados
- **SQLite** (`reports.db`, ideal para servidores individuales).
- **MySQL** (recomendado para redes BungeeCord / Velocity, con pool configurable y caché de prepared statements).

### Tablas y migraciones automáticas

1. **`sr_reports`:** almacena `id`, `reporter_uuid`, `reporter_name`, `reported_uuid`, `reported_name`, `reason`, `offense_type`, `priority`, `server_name`, `status`, `handler_uuid`, `handler_name`, `close_reason`, `closed_at`, `created_at`, `updated_at`, `discord_message_id`.
2. **`sr_comments`:** almacena comentarios internos (`id`, `report_id`, `author_uuid`, `author_name`, `content`, `created_at`).
3. **`sr_staff_prefs`:** almacena preferencias por UUID (`uuid`, `notifications_enabled`, `language`).

Incluye creación automática de índices (`idx_sr_reported_created`, `idx_sr_status`, `idx_sr_offense`, `idx_sr_comments_report`) y migraciones seguras de columnas para bases de datos existentes.

---

## ⚙️ Configuración (`config.yml`)

### Feature Toggles (`features.*`)

| Clave | Por defecto | Descripción |
| --- | --- | --- |
| `staff-gui` | `true` | Habilita la apertura de la GUI de reportes con `/report`. |
| `default-view` | `"HEADS"` | Vista inicial de la cola (`HEADS` o `BOOKS`). |
| `view-mode-toggle` | `true` | Muestra el botón para alternar entre Cabezas y Libros. |
| `sorting` | `true` | Habilita el botón de ordenamiento. |
| `offense-filter` | `true` | Habilita el filtro por categoría de ofensa. |
| `status-filter` | `true` | Habilita el filtro por estado / cola activa. |
| `stats-refresh-button` | `true` | Muestra el botón de estadísticas globales y refresco. |
| `language-selector` | `true` | Muestra el selector de idioma en GUI y habilita `/report lang`. |
| `notification-toggle` | `true` | Permite silenciar/activar alertas con `/report toggle` y en GUI. |
| `chat-alerts` | `true` | Envía alertas en chat al staff cuando llega un reporte. |
| `clickable-chat-alerts` | `true` | Hace las alertas clicables con tooltip para abrir el reporte. |
| `notify-status-updates` | `true` | Notifica en chat cuando cambia el estado de un reporte. |
| `priorities` | `true` | Activa prioridades, escalado 24h y selector de prioridad. |
| `close-reasons` | `true` | Activa el menú de cierre con motivo. |
| `comments` | `true` | Activa los comentarios internos del staff. |
| `teleport` | `true` | Activa el teletransporte local y cross-server. |
| `bulk-resolve` | `true` | Activa el botón *Resolver Todos* en Gestión de Usuario. |
| `allow-offline-reports` | `true` | Permite reportar jugadores offline en caché o en otro servidor. |
| `skinsrestorer` | `true` | Habilita la resolución de cabezas mediante SkinsRestorer. |
| `cooldown` | `true` | Activa el tiempo de espera entre reportes. |
| `duplicate-protection` | `true` | Evita reportes repetidos al mismo jugador en un intervalo. |
| `preset-reasons-tab` | `true` | Sugiere razones predefinidas en el autocompletado. |

### Otras secciones principales
- `server-name` y `date-format`: nombre fallback del servidor y formato de fecha (`dd.MM.yyyy HH:mm:ss`).
- `language`: idioma por defecto y detección automática de cliente.
- `storage`: motor (`SQLITE` / `MYSQL`), credenciales, SSL y tamaño del pool.
- `bungee`: activación de sincronización por canal de mensajes.
- `reports`: cooldown, ventana de duplicados, auto-reporte, protección de bypass, límites de longitud, prioridad por defecto/permisos, umbrales de escalado 24h, categorías de ofensas y razones sugeridas.
- `sounds`: activación y claves de sonido (`new-report`, `gui-click`, `status-change`, `error`).
- `discord`: idioma de embeds, Webhook y Bot interactivo JDA.

---

## 🏗️ Arquitectura del Proyecto

```text
SolarReports/
├── pom.xml
└── src/main/
    ├── java/dev/eychro/solarReports/
    │   ├── SolarReports.java               # Clase principal, ciclo de vida, alertas y caché de preferencias
    │   ├── bungee/
    │   │   └── BungeeBridge.java           # Mensajería BungeeCord/Velocity y teletransporte cross-server
    │   ├── command/
    │   │   └── ReportCommand.java          # Comando /report, subcomandos, validaciones y tab-complete
    │   ├── discord/
    │   │   └── DiscordService.java         # Integración dual: Webhook HTTP y Bot interactivo JDA 5
    │   ├── gui/
    │   │   ├── GuiManager.java             # Lógica de las 5 GUIs, eventos de inventario y prompts de chat
    │   │   └── SolarGui.java               # Abstracción de InventoryHolder y utilidades de ítems
    │   ├── i18n/
    │   │   └── LanguageManager.java        # Carga de idiomas, conversor Legacy -> MiniMessage y helpers
    │   ├── model/
    │   │   ├── GlobalStats.java            # Contadores globales (abiertos, en progreso, 24h)
    │   │   ├── OffenseType.java            # Categorías de infracción y clasificador por palabras clave
    │   │   ├── QueueFilter.java            # Filtros de cola/estado
    │   │   ├── Report.java                 # Record principal de reporte
    │   │   ├── ReportComment.java          # Record de comentario interno
    │   │   ├── ReportPriority.java         # Niveles de prioridad y escalado
    │   │   ├── ReportStatus.java           # Estados del reporte y colores para Discord
    │   │   ├── ReportedPlayerSummary.java  # Resumen agregado por jugador reportado
    │   │   ├── SortMode.java               # Modos de ordenamiento de la cola
    │   │   └── StaffPreferences.java       # Preferencias de idioma y notificaciones del staff
    │   ├── skin/
    │   │   └── SkinService.java            # Resolución asíncrona de cabezas con SkinsRestorer v15 y caché
    │   └── storage/
    │       └── StorageManager.java         # Persistencia asíncrona SQLite/MySQL con HikariCP
    └── resources/
        ├── plugin.yml                      # Metadatos, comandos, permisos y librerías runtime
        ├── config.yml                      # Configuración general y feature toggles
        └── messages/
            ├── es.yml                      # Traducción al español
            ├── en.yml                      # Traducción al inglés
            ├── pt.yml                      # Traducción al portugués
            └── fr.yml                      # Traducción al francés
```

---

## 👤 Autor

- **eychro**
