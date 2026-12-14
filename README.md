# KeyGuard

Teclado experimental en Kotlin para Android 9 o posterior. Distribución QWERTY en español de México inspirada en el Galaxy A34 5G. Sin permiso de Internet ni historial de escritura.

## Prueba en Android

1. En Actions abre una ejecución correcta de Android y descarga KeyGuard-debug. Descomprime el ZIP e instala el APK de prueba.
2. En Ajustes → Administración general → Lista de teclados y predeterminado, activa KeyGuard y selecciónalo. No hay icono de inicio.
3. En una nota prueba «¡Qué año!» y el borrado. Mantén pulsada una vocal para acentuarla. Usa !#1 para otros signos y ••• para la ü.
4. Vuelve al teclado anterior desde el globo. Evita escribir información sensible durante las pruebas.

El portapapeles pega texto solo al pulsarlo. La barra superior muestra emojis, portapapeles, configuración y •••. El engranaje abre los ajustes propios de KeyGuard. Para cambiar los accesos de ••• edita la lista shortcuts en app/src/main/assets/layout.json y actualiza su copia en KeyGuard.html. Conserva la flecha de regreso y hasta cinco accesos. Los iconos son provisionales. No incluye dictado propio, predicción, autocorrección ni motor Rust.

Para compilar usa JDK 17, SDK Android 35 y Gradle 8.9 con `gradle :app:assembleDebug`.

## Vista previa

Descarga KeyGuard.html y ábrelo en el navegador. Permite probar la distribución, letras, acentos, signos, emojis y borrado. Los accesos del sistema solo funcionan en Android. La distribución del HTML incluye una copia de layout.json. La vista previa conserva los ajustes hasta recargar la página.

## Símbolos

Pulsa !#1 para abrir los símbolos. Cambia de página con 1/2 y 2/2. ABC vuelve a las letras. En la segunda página encontrarás monedas, figuras y los signos ¡ y ¿.

Ejecuta `node tests/preview.cjs` desde la raíz para comprobar la distribución y la escritura de ambas páginas en la lógica de la vista previa.

## Ajustes y escritura

Pulsa ⚙ y toca cada fila para cambiar su valor. Vuelve con la flecha. En Android se guardan las preferencias de KeyGuard en el dispositivo.

- Elige teclado completo o de una mano a izquierda o derecha.
- Alterna entre tema claro y oscuro.
- Oculta la fila de números en letras. Las páginas de símbolos conservan sus números.
- Activa o desactiva las mayúsculas automáticas y el punto al pulsar dos veces la barra espaciadora tras una letra o un número. En Android estas funciones se limitan a campos de texto ordinario y se omiten en contraseñas, correos y URL.
- Pulsa dos veces ⇧ para fijar las mayúsculas. Pulsa una vez para soltarlas.
- En Android, los campos de teléfono y número tienen distribución propia. El signo y el punto decimal dependen del tipo solicitado por la aplicación.

## Verificación en un Galaxy A34

1. Comprueba en una nota que dos espacios rápidos después de «Hola» producen «Hola. » y que la siguiente letra aparece en mayúscula. Desactiva la opción y repite.
2. Cambia el tema y el lado del teclado. Cierra y vuelve a abrir la nota para comprobar que se conservan.
3. Comprueba la distribución en campos de número entero, decimal y teléfono. En un campo de contraseña de prueba usa datos ficticios para comprobar que no se altere el texto.
4. Prueba las dos páginas de símbolos, las tildes y el regreso al teclado completo en vertical y horizontal.

## Referencias de diseño

- [Samsung México, funciones del teclado Galaxy](https://www.samsung.com/mx/support/mobile-devices/how-to-find-the-useful-features-of-the-samsung-keyboard-on-your-galaxy-phone/)
- [Samsung, barra de herramientas y modo de una mano](https://www.samsung.com/us/support/answer/ANS10001592/)
- [Samsung, mayúsculas y puntuación](https://www.samsung.com/us/support/answer/ANS10013525/)
- [Android, desarrollo de métodos de entrada](https://developer.android.com/develop/ui/views/touch-and-input/creating-input-method)
