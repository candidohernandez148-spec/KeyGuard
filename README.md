# KeyGuard 0.4 · Experimental

Teclado Android en español de México para probar en Galaxy A34 5G. Kotlin controla la escritura y las sugerencias. Rust busca sugerencias para errores en teclas vecinas y reconoce trazos con un vocabulario reducido en ARM64. Sin permiso de Internet en el manifiesto.

## Diseño

![Esquema del teclado oscuro de KeyGuard](docs/teclado.svg)

La ilustración representa las proporciones del diseño vertical. El aspecto final depende de la pantalla y de la tipografía del teléfono.

La barra superior alterna entre tres accesos y hasta tres sugerencias sin mover la fila de letras. Durante la escritura, pulsa ← para recuperar los accesos a emojis, portapapeles y ajustes. El borde azul identifica una tarjeta fijada. Las teclas de control y las categorías usan los mismos trazos en Android y en la vista previa. Las separaciones internas de las teclas conservan área táctil en Android.

## Prueba

- Abre KeyGuard.html en un navegador moderno para probar la distribución, las sugerencias y la edición. El prototipo no instala un teclado. La calculadora, el motor Rust, SQLite, la vibración y la integración con el portapapeles del sistema son funciones de Android. En la vista previa, ＋ guarda la selección del campo de prueba o todo su contenido si no hay selección.
- Para Android, busca una ejecución correcta de Android en GitHub Actions y descarga el artefacto KeyGuard-debug si se ha generado. Descomprime e instala el APK de prueba. No hay icono de inicio.
- Activa KeyGuard desde Ajustes → Administración general → Lista de teclados y predeterminado. Usa el globo para cambiar de teclado. Prueba inicialmente con datos ficticios.

## Controles

- Mantén una vocal para acentuar, pulsa dos veces ⇧ para fijar mayúsculas y dos veces espacio tras una palabra para añadir un punto. Mantén espacio y arrastra a los lados para mover el cursor. Mantén borrar para repetir.
- !#1 muestra símbolos, 1/2 y 2/2 cambian de página y ABC vuelve a letras.
- ☺ abre 361 emojis en nueve categorías, con ocho columnas, recientes, favoritos y filtros por tema. Mantén pulsado un emoji para añadirlo o quitarlo de favoritos. Los favoritos y recientes duran mientras el servicio permanece en memoria. El dibujo depende de la fuente del dispositivo.
- En el portapapeles pulsa Pegar actual para pegar directamente, o ＋ para conservar manualmente una tarjeta de texto de hasta 2000 caracteres. Se admiten 12 tarjetas en memoria. Las copias marcadas como sensibles no se guardan. No se muestran tarjetas en campos de contraseña.
- Pulsa 📌 y luego una tarjeta para fijarla durante 10 minutos o soltarla. Las tarjetas sin fijar duran 60 segundos. Pulsa la papelera y una tarjeta para borrarla de KeyGuard. Esto no modifica el portapapeles de Android. No se captura automáticamente el historial.
- ⚙ agrupa los ajustes en Diseño, Escritura, Sugerencias y Gestos. Cada toque cambia el valor de una opción. Las preferencias se conservan en Android. La pestaña Sugerencias permite borrar el vocabulario aprendido o restablecer ajustes por separado.
- ⚙ → Herramientas ofrece signos rápidos, selección, flechas, cortar, copiar, pegar, deshacer, rehacer, frases y una calculadora de operaciones sucesivas. También puedes deslizar dos dedos a izquierda o derecha para deshacer o rehacer. Las acciones dependen del editor.
- Pulsa una sugerencia para aceptarla. Prueba «mañ», «bds» o «buenos » en una nota. El diccionario incluido es inicial. La corrección automática opcional reconoce una lista corta de errores en minúsculas. Prueba «grasias» seguido de espacio y un retroceso inmediato para recuperar la entrada original.

## Gestos y campos especiales

En ⚙ → Gestos cambia el tiempo de pulsación larga (420, 280 o 600 ms), el ritmo de borrado (80, 45 o 140 ms por repetición) y el comportamiento al mantener espacio (cursor, espacios repetidos o desactivado). Puedes mostrar símbolos alternativos en las teclas y activar la vista previa de letras. Las dos opciones están desactivadas de inicio. Los tiempos son ajustes propios de KeyGuard.

En un campo de correo, @ sustituye a la coma. En una dirección web aparece / en esa posición. Mantén pulsado el punto en ambos casos para insertar .com. En el prototipo HTML puedes simular estos tres tipos de campo con el selector superior. En Android la aplicación que recibe el texto indica el tipo de campo.

## Datos y límites

Las sugerencias usan el contexto inmediato de campos de escritura ordinarios. Aprendizaje, reemplazos automáticos, vibración y gestos de escritura están desactivados inicialmente. Si activas el aprendizaje, se almacenan localmente hasta 500 palabras con sus frecuencias al pulsar espacio en campos de prosa admitidos. Evita escribir datos sensibles en campos normales. Desactivar el aprendizaje conserva el diccionario hasta borrarlo explícitamente. No se aprende en campos identificados como contraseñas, correo, URL, números o sin personalización.

El reconocimiento experimental compara el recorrido por teclas con las palabras incluidas. Puede no encontrar una palabra o elegir una incorrecta. No hay un modelo neuronal, un historial permanente del portapapeles ni servicios de voz. El teclado de una mano ajusta el ancho. En ⚙ → Herramientas pulsa Flotante y arrastra el tirador dentro del área del teclado. Toca el tirador para anclarlo. Esta función es experimental. La vista previa web no accede a un historial del sistema.

## Desarrollo

Ejecuta node tests/preview.cjs desde la raíz. La prueba usa elementos simulados y no valida el aspecto o los gestos en un teléfono. El archivo HTML incorpora una copia de app/src/main/assets/layout.json que debe mantenerse sincronizada.

Para Android sin trazos usa Gradle 8.9, JDK 17, SDK 35 y gradle :app:testDebugUnitTest :app:assembleDebug. El flujo .github/workflows/android.yml añade cargo test en engine, compila libkeyguard.so con el NDK para ARM64 y verifica su presencia dentro del APK. Para reproducir esa variante sigue los pasos de ese flujo.

Antes de distribuir, comprobar los gestos y las selecciones en notas, chat, navegador, teléfono y campos de prueba privados. Verificar en el dispositivo que se detenga el borrado al soltar, que teclado y ajustes se adapten a la rotación y que las preferencias persistan tras reiniciar.


## Referencias de interacción

- [Gboard y las sugerencias sobre las teclas](https://support.google.com/gboard/answer/7068415)
- [Microsoft SwiftKey y la selección entre tres palabras](https://support.microsoft.com/en-us/swiftkey-keyboard/how-does-the-microsoft-swiftkey-prediction-bar-work)
- [HeliBoard y la visibilidad de la barra de herramientas](https://github.com/HeliBorg/HeliBoard/wiki/5.-Toolbar)

[Revisión de teclados abiertos y pruebas de edición](docs/edicion.md)
