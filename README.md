# KeyGuard

Teclado experimental en Kotlin para Android 9 o posterior. Distribución QWERTY en español de México inspirada en el Galaxy A34 5G. Sin permiso de Internet ni historial de escritura.

## Prueba en Android

1. En Actions abre una ejecución correcta de Android y descarga KeyGuard-debug. Descomprime el ZIP e instala el APK de prueba.
2. En Ajustes → Administración general → Lista de teclados y predeterminado, activa KeyGuard y selecciónalo. No hay icono de inicio.
3. En una nota prueba «¡Qué año!» y el borrado. Mantén pulsada una vocal para acentuarla. Usa !#1 para otros signos y ••• para la ü.
4. Vuelve al teclado anterior desde el globo. Evita escribir información sensible durante las pruebas.

El portapapeles pega texto solo al pulsarlo. La barra superior muestra emojis, portapapeles, configuración y •••. El engranaje abre los ajustes de teclados de Android. Para cambiar los accesos de ••• edita la lista shortcuts en app/src/main/assets/layout.json y actualiza su copia en KeyGuard.html. Conserva la flecha de regreso y hasta cinco accesos. Los iconos son provisionales. No incluye dictado propio, predicción, autocorrección ni motor Rust.

Para compilar usa JDK 17, SDK Android 35 y Gradle 8.9 con `gradle :app:assembleDebug`.

## Vista previa

Descarga KeyGuard.html y ábrelo en el navegador. Permite probar la distribución, letras, acentos, signos, emojis y borrado. Los accesos del sistema solo funcionan en Android. La distribución del HTML incluye una copia de layout.json.

## Símbolos

Pulsa !#1 para abrir los símbolos. Cambia de página con 1/2 y 2/2. ABC vuelve a las letras. En la segunda página encontrarás monedas, figuras y los signos ¡ y ¿.

Ejecuta `node tests/preview.cjs` desde la raíz para comprobar la distribución y la escritura de ambas páginas en la lógica de la vista previa.
