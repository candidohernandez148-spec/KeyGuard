# Edición en KeyGuard 0.3.1

## Referencias revisadas

- [AnySoftKeyboard · AnySoftKeyboardSuggestions](https://github.com/AnySoftKeyboard/AnySoftKeyboard/blob/main/ime/app/src/main/java/com/anysoftkeyboard/ime/AnySoftKeyboardSuggestions.java). La gestión de selección distingue los cambios esperados de los movimientos del usuario. KeyGuard invalida el doble espacio y la reversión de una palabra si la selección observada no coincide con el destino previsto.
- [HeliBoard · InputLogic](https://github.com/HeliBorg/HeliBoard/blob/main/app/src/main/java/helium314/keyboard/latin/inputlogic/InputLogic.java). Se revisaron el tratamiento del cursor, las operaciones de edición agrupadas y la cancelación del temporizador de puntuación. KeyGuard comprueba los dos lados del cursor y conserva la edición agrupada.
- [AOSP LatinIME · InputLogic](https://android.googlesource.com/platform/packages/inputmethods/LatinIME/+/master/java/src/com/android/inputmethod/latin/inputlogic/InputLogic.java). Se revisaron los límites de palabra y la gestión del espacio. KeyGuard evita completar una palabra cuando aún hay letras a la derecha y respeta la puntuación existente.
- [Android · InputType](https://developer.android.com/reference/android/text/InputType) y [EditorInfo](https://developer.android.com/reference/android/view/inputmethod/EditorInfo). KeyGuard utiliza una política conservadora para omitir predicción, aprendizaje y sustituciones cuando el editor solicita no sugerir, administra el autocompletado o desactiva el aprendizaje personalizado.

Las implementaciones se escribieron para KeyGuard. No se incorporaron bibliotecas, diccionarios ni archivos de los otros teclados.

## Casos reproducidos antes de corregir

| Acción | Antes en la vista previa | Criterio de aceptación |
|---|---|---|
| Con corrección activa, insertar un espacio entre «grasias» y «XYZ» | Corregía una parte de la palabra original | Separar sin cambiar letras |
| Teclear espacio, mover el cursor detrás de otro espacio y pulsar espacio rápidamente | Añadía un punto en la segunda posición | El movimiento cancela el doble toque |
| Conservar una sugerencia para «ho» y desplazar el cursor a otra aparición | Modificaba la segunda aparición | Descartar la sugerencia anterior |
| Completar «ho» ante « mundo» | Duplicaba el espacio | Conservar un solo espacio |

## Verificación

Ejecuta `node tests/preview.cjs` para la lógica de la vista previa. Los casos de Android se encuentran en `EditingTest.kt` y se ejecutan con `gradle :app:testDebugUnitTest`. Las pruebas de lógica no sustituyen las de interacción en el teléfono.

En el A34, prueba con una nota ficticia y un navegador. Mantén pulsado borrar, cambia de app y comprueba que no se borre contenido del campo siguiente. Arrastra el cursor desde espacio y verifica que se actualicen las propuestas al soltar. Comprueba un campo con autocompletado propio y una contraseña de prueba. Prueba tanto el cambio automático de mayúsculas como el bloqueo manual.
