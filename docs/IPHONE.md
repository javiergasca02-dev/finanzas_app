# Instalar Finanzas en el iPhone desde Windows

Necesitas un iPhone con iOS 17 o posterior, un cable, un ordenador con Windows y un Apple ID gratuito.

## 1. Preparar el ordenador (una vez)
1. Instala **iTunes** e **iCloud** descargados de apple.com, no de la Microsoft Store.
2. Instala **Sideloadly** desde sideloadly.io.
3. En [Releases](../../../releases), abre la última «Finanzas para iPhone» y descarga el archivo `.ipa`.

## 2. Instalar
1. Conecta el iPhone, desbloquéalo y pulsa «Confiar».
2. Abre Sideloadly y arrastra el `.ipa`.
3. Escribe tu Apple ID y pulsa **Start**. Te pedirá la contraseña y el código de verificación. Sideloadly es un programa de terceros: si prefieres, usa un Apple ID secundario solo para esto.
4. No quites las extensiones en las opciones avanzadas: son los widgets.

## 3. Primera vez en el iPhone
1. Ajustes → General → VPN y gestión de dispositivos → tu Apple ID → **Confiar**.
2. Ajustes → Privacidad y seguridad → **Modo de desarrollador** → activar y reiniciar.
3. Abre Finanzas.

## 4. Traer tu cartera
1. En Android: Ajustes → exportar copia. Pásate el archivo (contiene tus cantidades: mejor por cable o en tu nube privada).
2. En iPhone: Ajustes → Importar copia.
3. En iPhone: Ajustes → Análisis y noticias → token de GitHub y frase `FINANZAS_KEY` → Guardar y probar.

Usa la misma lista de valores en los dos móviles: comparten el servidor de análisis y manda la última lista que se suba.

## Límites de la cuenta gratuita de Apple
- La app deja de abrirse a los 7 días si no se renueva. Sideloadly puede renovarla solo si el ordenador está encendido y ve el iPhone. Los datos se conservan mientras no borres la app.
- Máximo 3 apps instaladas así a la vez.
- Con la cuenta de desarrollador de Apple (de pago) dura un año.

## Widgets
Mantén pulsada la pantalla de inicio → Editar → Añadir widget → Finanzas. iOS decide cada cuánto se actualizan; la app lo pide cada 15 minutos con la bolsa abierta.
