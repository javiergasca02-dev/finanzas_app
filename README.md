# Finanzas · seguimiento de inversiones

App Android personal para seguir una cartera de **acciones (Trade Republic)** y **fondos indexados (MyInvestor)**, con widgets, noticias verificadas, análisis técnico explicado y resúmenes generados por IAs gratuitas.

> No es asesoramiento financiero. La app reúne información pública y la explica; las decisiones son tuyas.

## Qué hace

| Parte | Qué incluye |
|---|---|
| **Cartera** | Acciones, fondos y total por separado. Valor, rentabilidad, evolución del día (con pre-market y after-hours), composición. Precios convertidos a euros. |
| **Ficha de cada acción** | Gráfico con soportes, resistencias, líneas de tendencia, medias y tu precio medio. Pestañas *Resumen*, *Análisis*, *Noticias*, *Entorno* y *Compras*. |
| **Análisis** | Señal combinada (45% técnico, 35% fundamentales, 20% noticias) con motivos a favor y en contra, análisis técnico con método explicado, patrones identificados *y descartados con el porqué*, PER, PER futuro, PEG, consenso de analistas y explicación redactada por IA. |
| **Tu regla de venta** | Beneficio mínimo para vender (X%), ajustable por acción. Si el modelo dice "vender" pero no llegas a tu X%, la app dice "mantener (tu regla)" y avisa si los datos se deterioran. |
| **Noticias** | Google News, Yahoo Finance, SEC (hechos relevantes oficiales) y opcionalmente Finnhub. Se agrupan por historia y se verifican: 🏛 oficial · ✅ confirmado por varios medios fiables · ❔ una fuente · ⚠️ rumor. Las de alto impacto sin confirmar llevan aviso. |
| **Entorno** | Para cada empresa: clientes, proveedores, materias primas, competidores, reguladores y figuras públicas (p. ej. NVIDIA → TSMC, Microsoft, AMD, controles de exportación, Trump, Secretario de Comercio…). Lo propone la IA y tú lo editas. Se buscan noticias de todo ese entorno. |
| **Fondos** | Evolución del valor liquidativo, estimación durante el día y explicación diaria: qué empresas del índice han empujado más (peso × variación), efecto euro/dólar y contexto. |
| **Noche y apertura** | After-hours y pre-market de EE. UU., futuros, noticias de la noche y resumen matinal (días laborables, 6:00–11:00). |
| **Widgets** | Cartera de acciones · Fondos · Acción concreta (con soportes) · Noticias. |
| **Alertas** | Movimientos bruscos, noticias de alto impacto, pérdida de soportes o superación de resistencias, patrones de alta confianza, resultados al día siguiente y resumen matinal. |
| **Fiscalidad** | Simulador "si vendo hoy" con FIFO y escala del ahorro del IRPF. |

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
- **IAs en relevo**: Gemini → Groq → Cerebras → Mistral → OpenRouter → Hugging Face → Pollinations. Si una llega al límite gratuito, sigue la siguiente. Sin configurar ninguna clave funciona con **Pollinations** (acceso anónimo, lento y con límites), pero se recomienda añadir al menos Gemini o Groq. Si no hay ninguna IA disponible, las noticias se clasifican con reglas.

## Puesta en marcha

### 1. Instalar la app
Descarga el APK desde **Releases** (o desde la pestaña *Actions → Compilar APK → Artifacts*) e instálalo en el móvil (permite "instalar apps desconocidas" para tu navegador o gestor de archivos). Las versiones nuevas se instalan encima sin perder datos.

También puedes abrir el proyecto en **Android Studio** y ejecutarlo directamente.

### 2. Elegir una clave de cifrado
Inventa una frase larga (p. ej. `mi-cartera-2026-hipopotamo-azul`). En GitHub: **Settings → Secrets and variables → Actions → New repository secret**

| Nombre | Valor |
|---|---|
| `FINANZAS_KEY` | tu frase (obligatorio) |

### 3. (Opcional) Claves de IAs gratuitas
Muy recomendable añadir al menos una (Gemini y Groq son las más generosas). Cuantas más añadas, más margen antes de llegar a los límites gratuitos. Todas tienen plan gratuito sin tarjeta:

| Secreto | Dónde conseguirlo |
|---|---|
| `GEMINI_API_KEY` | aistudio.google.com → Get API key |
| `GROQ_API_KEY` | console.groq.com → API Keys |
| `CEREBRAS_API_KEY` | cloud.cerebras.ai → API Keys |
| `MISTRAL_API_KEY` | console.mistral.ai (plan Experiment) |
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

## Límites a tener en cuenta
- Android solo deja actualizar en segundo plano cada **15 min**. La **sesión activa** (Ajustes) actualiza cada 1–5 min en horario de mercado, con una notificación fija y más consumo de batería.
- Los precios vienen de Yahoo Finance (gratuito, puede tener ~15 min de retraso en algunos mercados). La sesión nocturna 24 h de EE. UU. no está en fuentes gratuitas; sí el pre-market, el after-hours y los futuros.
- GitHub puede retrasar unos minutos las ejecuciones programadas, y las desactiva si el repositorio pasa 60 días sin actividad (se reactivan en la pestaña Actions).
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
  technical.py          Soportes, tendencias, patrones con explicación
  news.py               Noticias: recogida, agrupación, verificación, clasificación
  llm.py                Cadena de IAs gratuitas con relevo
  funds.py              Explicación diaria de fondos
  recommend.py          Señal combinada
.github/workflows/      backend.yml (cada 15 min) · android.yml (compila el APK)
keystore/               Clave de firma de depuración compartida (para que las versiones se actualicen sin desinstalar)
```

## Publicar una versión
Cada cambio que se sube a `main` compila automáticamente el APK y crea una *Release* nueva (`v1.0.N`) con el archivo listo para instalar.
Para una versión con número propio: `git tag v1.1.0 && git push origin v1.1.0`.
