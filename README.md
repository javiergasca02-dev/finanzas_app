# Finanzas · seguimiento de inversiones

App Android personal para seguir una cartera de **acciones (Trade Republic)** y **fondos indexados (MyInvestor)**, con widgets, noticias verificadas, análisis técnico explicado y resúmenes generados por IAs gratuitas.

> No es asesoramiento financiero. La app reúne información pública y la explica; las decisiones son tuyas.

## Qué hace

| Pantalla | Qué ves |
|---|---|
| **Inicio** | Cuánto tienes, cuánto ganas hoy y en total, qué ha pasado y por qué, citas de la semana, tus fondos y acciones y las favoritas. El ojo oculta las cantidades. |
| **Buscador** | Busca cualquier acción y pulsa *Analizar*. Queda en *Consultas recientes* 2 días y luego se quita sola (sigue en el historial del buscador). |
| **Cartera → Reparto** | Sectores, posiciones y países (mirando también dentro de los fondos), avisos de concentración y quién gana o pierde. |
| **Cartera → Evolución** | Valor frente a lo invertido y frente a haberlo metido todo en el S&P 500, con cada compra y venta marcada. |
| **Cartera → Historial** | Ganado en cada valor en € y % (cobrado y sin vender) y todas las compras y ventas. |
| **Semana** | Resultados de tus empresas, favoritas y las que más pesan en tu fondo; dividendos; Fed y BCE; empleo e inflación; festivos. |
| **Noticias** | Resumen por fondo y acción, y lista por importancia. Caducan solas: 36 h las de impacto bajo, 3 días las medias, 5 las altas (en Ajustes puedes acortarlo). |
| **Ficha de una acción** | En pocas palabras, tu posición, próximas citas y qué opinan los analistas. *Análisis a fondo* añade gráfico técnico, señales, entorno y ratios. |
| **Antes de comprar** | Seis notas (precio, crecimiento, solidez, analistas, momento, estabilidad), avisos, y cómo quedaría tu cartera con la cantidad que elijas. |
| **Widgets** | Cartera, fondos, acción concreta, novedades y *Esta semana*. |

### Cómo se valora a los analistas
Suelen ser optimistas, así que la nota solo sube si destacan sobre lo habitual, hay margen de precio y su opinión no empeora. Si las firmas que han revisado su objetivo en los últimos 60 días dicen algo distinto del objetivo medio, se usa el de ellas. La *fiabilidad* baja si hay pocos analistas o están muy en desacuerdo.

### Compras y ventas
Botón «+ Compra o venta» en Inicio, Cartera y cada ficha. Propone el precio de ese día, admite precio o importe total y avisa si vendes más de lo que tenías. En los gráficos cada compra sale con una **C** y cada venta con una **V**. Para corregir o borrar una, tócala en Cartera → Historial.

### En iPhone
Hay una app nativa en `ios/` con los mismos datos y servidor. Instalación desde Windows: [docs/IPHONE.md](docs/IPHONE.md).

## Cómo funciona (todo gratis)

```
 Móvil (app)                      GitHub (este repositorio, público)
 ───────────                      ──────────────────────────────────
 Tus compras y precios  ──X──►    (nunca salen del móvil)
 Lista de valores a vigilar ────► rama `config`  config.enc.json  (cifrado)
                                       │
                                       ▼  cada 15 min: GitHub Actions
                                  backend/ (Python): precios, análisis técnico,
                                  noticias, fondos + cadena de IAs gratuitas
                                       │
 Análisis, noticias, alertas ◄──── rama `data`  latest.enc.json  (cifrado)
```

- Todo lo que se guarda en el repositorio va **cifrado con AES-256-GCM** usando tu clave. El repositorio es público, pero nadie puede leer qué valores sigues.
- Los nombres de tus valores también se **ocultan en los registros** de GitHub Actions.
- **IAs en relevo**: Gemini → Groq → Cerebras → OpenRouter → Hugging Face → Pollinations. Si una llega al límite gratuito, sigue la siguiente. Sin configurar ninguna clave funciona con **Pollinations** (acceso anónimo, lento y con límites), pero se recomienda añadir al menos Gemini o Groq. Si no hay ninguna IA disponible, las noticias se clasifican con reglas.

## Puesta en marcha

### 1. Instalar la app
Descarga el APK desde **Releases** (o desde la pestaña *Actions → Compilar APK → Artifacts*) e instálalo en el móvil (permite "instalar apps desconocidas" para tu navegador o gestor de archivos). Las versiones nuevas se instalan encima sin perder datos.

También puedes abrir el proyecto en **Android Studio** y ejecutarlo directamente.

### 2. Elegir una clave de cifrado
Inventa una frase larga (p. ej. `cinco o más palabras al azar; no uses ningún ejemplo publicado`). En GitHub: **Settings → Secrets and variables → Actions → New repository secret**

| Nombre | Valor |
|---|---|
| `FINANZAS_KEY` | tu frase (obligatorio) |

Para publicar versiones hacen falta otros dos secretos, `SIGNING_KEYSTORE` y `SIGNING_PASSWORD` (la clave de firma; guarda una copia fuera de GitHub, sin ella no se puede actualizar la app).

### 3. (Opcional) Claves de IAs gratuitas
Muy recomendable añadir al menos una (Gemini y Groq son las más generosas). Cuantas más añadas, más margen antes de llegar a los límites gratuitos. Todas tienen plan gratuito sin tarjeta:

| Secreto | Dónde conseguirlo |
|---|---|
| `GEMINI_API_KEY` | aistudio.google.com → Get API key |
| `GROQ_API_KEY` | console.groq.com → API Keys |
| `OPENROUTER_API_KEY` | openrouter.ai → Keys (usa modelos `:free`) |
| `HF_TOKEN` | huggingface.co → Settings → Access Tokens |
| `POLLINATIONS_API_KEY` | enter.pollinations.ai (opcional: más límite que el acceso anónimo) |
| `FINNHUB_API_KEY` | finnhub.io (más noticias por empresa) |

Para cambiar el orden de las IAs: variable de repositorio `LLM_ORDER` (p. ej. `groq,gemini,pollinations`).

### 4. Token para que la app envíe tu lista de valores
GitHub → **Settings → Developer settings → Fine-grained tokens → Generate new token**:
- *Repository access*: solo `finanzas_app`
- *Permissions*: **Contents: Read and write** y **Actions: Read and write**

### 5. Configurar la app
En **Ajustes → Servidor**: usuario `javiergasca02-dev`, repositorio `finanzas_app`, la misma clave que `FINANZAS_KEY` y el token. Pulsa **Guardar y probar** y luego **Analizar ahora**. En unos minutos aparecerán análisis, noticias y el entorno de cada valor.

### 6. Añadir posiciones y widgets
- **Acciones**: botón + → busca (p. ej. "NVIDIA") → elige la cotización principal (NVDA, NASDAQ) → indica compra, cantidad y precio en euros.
- **Fondos**: pestaña Fondos → + → busca por ISIN.
- **Widgets**: mantén pulsado el escritorio → Widgets → Finanzas.

## Seguridad
- Cantidades y precios de compra no salen del móvil. La lista de valores va cifrada (AES-256-GCM).
- El token y la frase se guardan cifrados con el almacén seguro de Android y no entran en las copias de seguridad.
- El token da acceso a escribir en el repositorio: no lo compartas. Cada persona debe usar su propia copia del repositorio.
- Bloqueo opcional con huella o contraseña al entrar en la app. Los widgets siempre se ven.
- Librerías fijadas por huella y revisadas cada mes.

## Límites a tener en cuenta
- Android solo deja actualizar en segundo plano cada **15 min**. La **sesión activa** (Ajustes) actualiza cada 1–5 min en horario de mercado, con una notificación fija y más consumo de batería.
- Los precios vienen de Yahoo Finance (gratuito, puede tener ~15 min de retraso en algunos mercados). La sesión nocturna 24 h de EE. UU. no está en fuentes gratuitas; sí el pre-market, el after-hours y los futuros.
- GitHub ejecuta el horario programado solo unas 5 veces al día. Por eso la app, con el token puesto, lanza el análisis cuando tiene más de 1 h en horario de mercado (8 h el resto). GitHub desactiva el horario si el repositorio pasa 60 días sin actividad (se reactivan en la pestaña Actions).
- Los fondos publican el valor liquidativo con un día de retraso: durante el día se muestra una **estimación** con un ETF que replica el mismo índice.

## Estructura
```
app/                    App Android (Kotlin, Jetpack Compose, Room, Glance, WorkManager)
  data/                 Base de datos, Yahoo Finance, cifrado, comunicación con GitHub
  domain/Finance.kt     FIFO, fiscalidad, regla de venta
  ui/                   Pantallas y gráficos
  widget/               Widgets
  work/                 Actualización periódica, notificaciones, sesión activa
backend/finanzas/       Análisis (Python) que corre en GitHub Actions
  agenda.py             Citas de los próximos días
  analysts.py           Opinión de analistas y notas de «antes de comprar»
  technical.py          Soportes, tendencias, patrones con explicación
  news.py               Noticias: recogida, agrupación, verificación, clasificación
  llm.py                Cadena de IAs gratuitas con relevo
  funds.py              Explicación diaria de fondos
  recommend.py          Señal combinada
.github/workflows/      backend.yml (cada 15 min) · android.yml (compila el APK)
```

## Publicar una versión
Cada cambio que se sube a `main` compila automáticamente el APK y crea una *Release* nueva (`v1.0.N`) con el archivo listo para instalar.
Para una versión con número propio: `git tag v1.1.0 && git push origin v1.1.0`.
