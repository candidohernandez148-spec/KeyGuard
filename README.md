# NexaDrive

Cliente Android experimental independiente que usa la API de Telegram y Mensajes guardados. Este proyecto se desarrolla en Kotlin, Jetpack Compose y Rust. Compila TDLib desde su código oficial con la interfaz JSONJava. No incluye credenciales ni código de TeleDrive.

## Instalación

En Actions abre una ejecución correcta de Android para el último commit y descarga NexaDrive-arm64. Extrae el ZIP e instala el APK de depuración en Android 8 o superior sobre ARM64. Las compilaciones de depuración de servidores distintos pueden usar firmas distintas. Conserva la clave de recuperación antes de reinstalar. Para compilar en Linux consulta los pasos exactos de .github/workflows/android.yml. Usa JDK 17, Gradle 8.11.1, NDK r27c, CMake 3.22.1 y Rust con aarch64-linux-android.

    bash tdlib.sh
    bash native.sh
    cargo test --manifest-path engine/Cargo.toml
    gradle :app:testDebugUnitTest :app:assembleDebug

## Primer uso

1. Registra tu aplicación personal en https://my.telegram.org/apps. Escribe el API ID y el hash de esa aplicación en el dispositivo. No los compartas ni los subas a GitHub.
2. Accede con una cuenta de Telegram existente, prefijo internacional, código y segundo factor si corresponde. No se admite crear cuentas nuevas.
3. Guarda la clave de 32 bytes en Base64 fuera del teléfono. Al reinstalar, elige «Tengo una clave» y sincroniza. La clave de Telegram y el inicio de sesión por sí solos no recuperan el contenido.
4. Escribe el nombre de una carpeta y pulsa Subir. Las carpetas se forman al guardar archivos. Guarda una copia local para abrir los documentos en otra aplicación. Sincroniza después de cambiar de dispositivo.
5. Prueba primero con un archivo prescindible. Compara su SHA-256 antes y después de descargar, prueba una interrupción y restaura desde otro dispositivo antes de depender del sistema.

## Alcance

Los bloques de 8 MiB se comprimen con Zstd si se reduce el tamaño y se cifran con AES-256-GCM, nonce aleatorio y contexto de archivo y posición. Cada manifiesto cifrado contiene nombre, carpeta, tamaño, referencias y SHA-256. El índice local y los favoritos usan preferencias cifradas con Android Keystore. La biometría bloquea la interfaz, no los trabajos en segundo plano.

Telegram puede observar horarios, tamaño, número de mensajes y etiquetas. No borres ni edites los mensajes NX1 desde Telegram. Las operaciones no son atómicas. Las interrupciones pueden dejar bloques huérfanos y una descarga interrumpida puede dejar un destino vacío. La pausa se aplica entre bloques. Desde Ajustes puedes buscar un canal privado propio y activar respaldos diarios en una red sin límite de datos. Se usa la fecha de modificación y tamaño del archivo para detectar cambios. No se incluyen subcarpetas. Los favoritos son locales. Guarda una copia independiente y revisa las condiciones de la API antes de distribuir una aplicación.

## Dependencias

TDLib 1.8.72, código oficial https://github.com/tdlib/td bajo Boost Software License 1.0. OpenSSL bajo Apache 2.0. Consulta tdlib.sh para la revisión y versiones. El APK es experimental y no tiene auditoría de seguridad.

## Verificación

El flujo «Verificar código Android y Rust» compila la interfaz Java de la revisión fijada de TDLib, ejecuta las pruebas Rust y comprueba desde Kotlin en Linux que JNI cifra, autentica y reconstruye los bloques. El flujo Android genera el APK ARM64 con las bibliotecas nativas reales. Las pruebas automáticas no acceden a cuentas. Para abrir contenido multimedia, pulsa Guardar y después Abrir copia verificada para elegir una aplicación local. La copia exportada queda descifrada en la ubicación elegida.

### Prueba manual en un dispositivo

- Comprueba el rechazo de un hash mal formado y el inicio con una cuenta de prueba. Nunca registres sus credenciales o códigos.
- Respalda un documento vacío, uno de 8 MiB y otro de más de 8 MiB. Interrumpe la red, reanuda y compara los tres SHA-256.
- Configura un segundo dispositivo con la misma clave. Busca la carpeta, descarga un archivo y revisa el resultado. Comprueba que una clave ajena no lo abra.
- Prueba selección de un canal privado propio, denegación de permisos y cancelación de respaldo. Verifica que no se modifican mensajes ajenos a NexaDrive.
- Prueba cierre de sesión y recuperación antes de considerar su uso diario.

### NexaDrive 0.1.3

La compilación de prueba de Actions usa -PparallelInstall para poder instalarse junto a versiones anteriores sin borrar datos. El nombre visible es NexaDrive. Si usas otra instalación, inicia sesión con la cuenta propietaria del canal y recupera tu bóveda con la clave original.

En Ajustes abre Por enlace, pega la invitación privada completa y pulsa Verificar enlace. La consulta se hace con checkChatInviteLink de TDLib. La app no se une a canales ni envía solicitudes de acceso. Solo acepta canales privados propios sin grupo vinculado ni eliminación automática. Toca el título verificado para guardar el destino. El enlace no se guarda en preferencias. Pulsa Sincronizar para recuperar archivos de NexaDrive que ya existan en ese destino. Los archivos de otros destinos no se trasladan automáticamente.

Si el respaldo diario está activo, desactívalo antes de seleccionar un nuevo destino. Después puedes reactivarlo. Para buscar por título usa Por nombre.

### Archivos y transferencias

En Archivos toca Recientes para alternar entre orden cronológico, nombre y tamaño. Transferencias muestra las subidas en cola, canceladas o interrumpidas. Reintentar usa el archivo original y el destino de la tarea. Si Android revocó el permiso de lectura, selecciona otra vez el documento. Quitar de la lista descarta el registro de trabajo, sin borrar el original ni los bloques ya enviados. Si el destino guardado aún no está disponible, la app conserva la selección y permite volver a verificarla con Sincronizar.

El índice local se conserva ante páginas vacías o repetidas. Una consulta completa con resultados solo retira entradas ausentes después de una confirmación individual de Telegram, hasta 30 comprobaciones por sincronización. Si se borra todo fuera de NexaDrive, pueden quedar entradas locales obsoletas. La aplicación muestra únicamente documentos de su formato cifrado. No importa automáticamente los archivos ordinarios del chat.

### Referencia técnica

Se revisaron el diagnóstico, las pruebas de paginación, la pasarela TDLib y el trabajo de transferencias de [TeleDrive](https://github.com/mitegab/teledrive/tree/acf2ab6728e91a360484b4fcc9bf8215019f7fbb). NexaDrive utiliza una implementación propia adaptada a sus manifiestos cifrados y canales privados.
