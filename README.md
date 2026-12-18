# NexaDrive 0.8.1

Galería y archivos cifrados para Android ARM64 desde Android 8. La app utiliza la API de Telegram mediante TDLib oficial. Es independiente de Telegram. El mecanismo de almacenamiento usa documentos de Mensajes guardados o de un canal privado propio, sin servidor intermediario.

## Instalación y traslado desde las versiones de prueba

Usa el APK Release firmado. La descarga automática de Actions incluye el APK **sin firmar**, destinado a quien administra la firma. La versión 0.8.1 usa el identificador estable mx.nexa.drive.android y puede coexistir con las pruebas antiguas. No borres la versión previa antes de comprobar la recuperación.

1. Obtén las credenciales de aplicación en https://my.telegram.org/apps y configura el API ID y el hash en el teléfono. Nunca publiques claves, invitaciones ni códigos.
2. Inicia sesión con una cuenta de Telegram existente. Copia la clave de la bóveda a un lugar seguro fuera del dispositivo. Si no existe un vínculo y ya tienes una clave, usa «Recuperar archivos».
3. Para volver a usar un canal privado, abre Ajustes y pega la invitación en Por enlace. Confirma su título y toca el botón de sincronización. Se comprueban propiedad, privacidad, grupo vinculado y borrado automático. La aplicación no se une a canales ni envía solicitudes.
4. Verifica con un archivo prescindible la carga, descarga y restauración desde otra instalación. Los documentos ordinarios de Telegram no aparecen automáticamente en el índice cifrado.

## Galería

En Fotos concede acceso a las fotos y videos que quieras ver. Mantén pulsada una miniatura para iniciar la selección. Toca otras miniaturas y elige Respaldar. La nube indica una entrada en el índice del destino seleccionado, no una comprobación en tiempo real de disponibilidad. Las miniaturas nuevas se incluyen dentro del manifiesto cifrado en dispositivos compatibles desde Android 10. Los archivos antiguos sin miniatura se representan por su nombre.

En Colecciones se agrupan los medios por álbum, favoritos, hash duplicado, privada y papelera. Las acciones de organización aplican a copias de la nube. Para mover o renombrar un documento toca el nombre en Nube. Telegram debe permitir editar el mensaje del índice. La papelera se purga después del plazo elegido, salvo si se elige Sin límite, en la próxima sincronización completa sin errores de índices. Los borrados manuales definitivos no se pueden deshacer.

En Colecciones → Elegir respaldo o N → Ajustes → Respaldo de fotos y videos puedes marcar varios álbumes o todos los visibles. La selección se guarda por volumen y ruta. Las carpetas creadas después requieren volver a seleccionarlas. Al actualizar, se mantiene el alcance anterior de Camera hasta que elijas otras carpetas. Para ver todas las fotos, concede el acceso completo en Permisos de Android. Los álbumes locales se muestran incluso sin activar respaldos. Android programa el trabajo aproximadamente cada 1, 6, 12 o 24 horas desde la hora elegida según batería, red y permisos. La opción Wi-Fi requiere conexión sin límite de datos. La opción Otras carpetas acepta varias ubicaciones y usa la frecuencia elegida al programarse y excluye subcarpetas. El acceso parcial en Android limita los elementos disponibles. Desactiva los respaldos antes de cambiar de destino.


## Privacidad y límites

El contenido se procesa en bloques de 4 u 8 MiB con compresión Zstandard selectiva y AES-256-GCM en Rust. El índice local se protege con Android Keystore. Los archivos se verifican con SHA-256. Telegram puede observar tamaño, horarios, cantidad de documentos y etiquetas NX1. No edites ni borres esos mensajes fuera de NexaDrive. Las transferencias interrumpidas pueden dejar bloques sin índice. La pausa se aplica entre bloques. Reintentar requiere acceso al documento original.

El visor de video remoto lee y autentica bloques bajo demanda. Las fotos y PDF se reconstruyen en la caché privada antes de abrirlos. El archivo temporal se elimina al cerrar el visor o al siguiente arranque. La sección privada requiere biometría y protege la vista en esta app. No oculta el original del teléfono ni añade una clave independiente. Las exportaciones quedan descifradas en el destino elegido. Es un proyecto experimental sin auditoría de seguridad.

## Compilación y firma

Consulta .github/workflows/android.yml para las dependencias de Linux, incluidas JDK 17, Gradle 8.11.1, SDK 35, NDK r27c, CMake 3.22.1 y Rust con destino aarch64-linux-android.

    bash tdlib.sh
    bash native.sh
    cargo test --locked --manifest-path engine/Cargo.toml
    gradle :app:testDebugUnitTest :app:assembleRelease

Firma el APK alineado solo en un equipo de confianza con apksigner y el mismo almacén privado para cada actualización. Incrementa versionCode con cada publicación. No agregues al repositorio la contraseña, el certificado privado ni archivos personales. La prueba de emulador utiliza una firma temporal, abre la pantalla de acceso sin credenciales y no interviene en la firma de distribución.

## Referencias

TDLib 1.8.72 se obtiene de https://github.com/tdlib/td bajo Boost Software License 1.0. OpenSSL se distribuye bajo Apache 2.0. Consulta tdlib.sh para conocer las revisiones. Se revisó [TeleDrive](https://github.com/mitegab/teledrive/tree/acf2ab6728e91a360484b4fcc9bf8215019f7fbb) como referencia para paginación y transferencias. La implementación de NexaDrive es independiente.

### Interfaz de Fotos

La pestaña Fotos organiza las miniaturas por día. Toca la marca de la fecha para seleccionar el día completo o mantén pulsada una imagen para iniciar la selección individual. Pellizca la cuadrícula o usa el menú de la primera fecha para elegir tres, cuatro o cinco columnas. En el visor desliza horizontalmente para cambiar de foto y usa dos dedos para ampliar.

Colecciones reúne álbumes, favoritos, papelera, carpeta privada y duplicados. Buscar acepta palabras del nombre, el álbum y la fecha en español y filtros por tipo y estado de copia. No se usa reconocimiento de caras. La nube superior abre Transferencias. El avatar N abre Ajustes. En ambas pantallas la flecha circular sincroniza el destino.

### Eliminar de la nube

En Fotos mantén pulsada una foto con copia, selecciona las demás y pulsa Eliminar de la nube. También puedes tocar el icono de papelera del visor o de Nube. La confirmación solo afecta a las entradas del destino de Telegram. No borra el original del teléfono ni descarga automáticamente los elementos sin copia local. Si no tienes una copia local y la necesitas, pulsa Guardar en la pestaña Nube antes de confirmar.

En Colecciones → Papelera o Nube → Papelera puedes restaurar la copia o eliminarla definitivamente. El índice y los bloques cifrados siguen en Telegram mientras están en la papelera. Los elementos vencidos se eliminan al completar una sincronización después del plazo elegido, salvo si se elige Sin límite. Los elementos privados deben sacarse primero de la sección privada.

El dispositivo recuerda, con almacenamiento cifrado local y por destino, qué contenido no debe respaldarse automáticamente de nuevo. La exclusión se compara por tamaño y SHA-256. También puede afectar a copias idénticas. Desde 0.8.0 una eliminación definitiva conserva en el destino una huella cifrada sin nombre ni contenido para excluir el mismo archivo en otros dispositivos. Para volver a subir un archivo tras el borrado definitivo, selecciónalo manualmente.

## Novedades de la actualización integral

Al abrir cada destino, NexaDrive migra su índice anterior a Room en una transacción y verifica las entradas cifradas antes de retirar el índice anterior. Los registros de archivo se cifran con la clave de la bóveda y contexto de cuenta, destino y mensaje. SQLite conserva identificadores de filas y el número de registros. Tras una sincronización completa se consulta solo el historial reciente. Para incorporar ediciones antiguas se fuerza una revisión completa en la primera sincronización que hagas pasadas 24 horas o cuando pulses Sincronización completa. No se purga la papelera al reconectar automáticamente.

En Ajustes → Almacenamiento y recuperación puedes:

- Ver los tamaños originales registrados, duplicados, papelera y caché cifrada de bloques. Esta caché es independiente de los archivos internos de TDLib. Vaciarla no libera el espacio de los originales.
- Ajustar la velocidad media en redes medidas. Las ráfagas de cada bloque y el tráfico de control no quedan limitados. Se procesan hasta dos bloques simultáneos en redes sin límite si la memoria lo permite. El rendimiento y el tiempo restante son estimaciones por bloque. En Android 12 o superior puedes solicitar ejecución prioritaria de una subida en cola, sujeta a las cuotas del sistema.
- Activar las copias solo al cargar, revisar la clave de recuperación y verificar las copias semanales en el destino activo. La verificación semanal viene desactivada. Requiere alimentación y red no medida. Puede descargar todos los archivos. Android puede interrumpir trabajos largos.
- Exportar un archivo .nxi cifrado y volver a importarlo. Solo se recuperan referencias y metadatos, nunca el contenido o la clave. Las entradas existentes tienen prioridad. Para migrar instala el APK firmado, inicia sesión, introduce la clave y vuelve a seleccionar el mismo destino antes de importar. Sincroniza y verifica antes de borrar el dispositivo anterior.
- Consultar publicaciones en GitHub. Los APK sin firmar de Actions no son actualizaciones instalables. La instalación requiere un APK firmado con el certificado de distribución y confirmación de Android.

Los canales previamente seleccionados se recuerdan por cuenta y se validan al elegirlos. Cambia de destino después de desactivar los respaldos. La detección previa compara SHA-256 con entradas activas del mismo tamaño. Un duplicado omitido no crea una segunda entrada. Para almacenar dos copias idénticas desactiva el filtro.

En Fotos desliza hacia arriba para ver detalles y hacia abajo para cerrar. El control lateral aparece en cronologías con más de 30 elementos y cuatro fechas distintas. Mantén pulsado y arrastra para añadir fotos a la selección. Desde un álbum, selecciona una foto y toca Usar de portada. Recuerdos muestra aniversarios.

El editor guarda una nueva copia JPEG de hasta 3072 píxeles por lado. Permite girar, recortar al centro y ajustar brillo. Los PDF se leen por página tocando el nombre del archivo y Leer PDF. Para subir desde otra aplicación usa Compartir → NexaDrive y confirma el destino. Mantén la app abierta hasta que termine el envío si el archivo usa permisos temporales. Con biometría activa, la interfaz vuelve a bloquearse al pasar a segundo plano y tras dos minutos de inactividad.

### Descargas, álbumes automáticos y pruebas

Guardar en la pestaña Nube crea un trabajo para el destino elegido mediante el selector de Android. La cola conserva las referencias cifradas. Una descarga interrumpida reutiliza los bloques autenticados de su carpeta temporal mientras Android no los haya expulsado. Necesita espacio temporal además del archivo que se exportará. La exportación no se escribe hasta verificar todos los bloques. Quitar el trabajo elimina sus temporales. Si el proveedor de archivos no conserva permisos tendrás que elegir la ubicación nuevamente.


La prueba de instalación usa el binario Release con firma temporal. La navegación, la migración, la lectura del índice exportado y la transferencia con interrupción se prueban en la variante de instrumentación con datos de prueba. La integración de transferencias utiliza un transporte simulado para no depender de una cuenta real. La publicación estable y las pruebas con Telegram real se gestionan por separado.

## Versión 0.5.0

Fotos, Colecciones, Buscar y Nube. No se usan modelos de clasificación. La búsqueda utiliza nombres, fechas, álbumes y tipo de medio. Las carpetas nuevas se muestran cuando Android las indexa y solo se respaldan al marcarlas. La hora inicial es aproximada y Android puede retrasarla. Para aplicar un intervalo nuevo a trabajos antiguos elígelo en Ajustes.

La eliminación se limita a Telegram. Desde cinco elementos se debe escribir la cantidad. Cada entrada guarda el plazo de papelera vigente al moverla. Las entradas anteriores mantienen 30 días. Actualiza los demás dispositivos antes de usar 60 días porque las versiones antiguas no conocen ese plazo. La recuperación requiere la clave y acceso a los mensajes. Una copia sin original local puede ser la última disponible.

## Distribución

La rama principal es `main`. Cada envío ejecuta la verificación de Kotlin y Rust, el empaquetado ARM64 y las pruebas de instalación y galería. Tras las pruebas, Android solicita la firma en el entorno `distribution` de GitHub Actions. La firma está activa si `NEXA_DISTRIBUTION` está vacía o vale `enabled`. Para suspenderla configura la variable del repositorio en `disabled`. Guarda `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` y `KEY_PASSWORD` como secretos en GitHub. Desde la versión 0.8.2 distribuida por Actions, la firma proviene del alias configurado en GitHub. Antes de cambiar desde una instalación con otro certificado, verifica tu clave de recuperación, la cuenta, el destino y los respaldos pendientes. Una instalación con otro certificado sin prueba de rotación requiere desinstalar la anterior y se pierden los datos privados de la aplicación. El flujo compara el certificado del APK con el del alias y guarda el APK y su suma SHA-256 en el artefacto con sufijo `-A34-firmado`.

Una ejecución manual de Android en `main` con distribución habilitada también prepara un borrador de GitHub Releases. Revisa el borrador antes de publicarlo. El instalador de la app espera una versión estable pública vX.Y.Z con NexaDrive-arm64.apk y NexaDrive-arm64.apk.sha256. Valida SHA-256, paquete, versión y certificado antes de abrir el instalador de Android.

## Guía de la versión 0.6.0

- En Fotos abre el menú de la primera fecha para agrupar por día, mes o año. Presentación avanza por las fotos cada 4,5 segundos. Detalles muestra los datos EXIF disponibles. Android puede ocultar las coordenadas.
- Las miniaturas muestran el estado de la cola manual. Verificada indica una comprobación completa en esta sesión. Las copias cifradas se pueden revisar en Almacenamiento y recuperación. La colección Nube muestra las filas visibles del índice en memoria con identificadores estables.
- Para recuperar una biblioteca configura la misma cuenta y clave, elige el canal, sincroniza por completo y pulsa Nube → Descargar biblioteca. Elige una carpeta con espacio libre suficiente y mantén abierta la aplicación. Se crea una carpeta nueva por ejecución. La opción incluye los archivos activos del canal, salvo los privados. Una interrupción puede dejar un archivo parcial. Usa Reanudar descarga en Nube para continuar el mismo lote. No se sobrescriben los originales. Comprueba el resultado antes de repetir el lote.
- En Ajustes, Distribuir archivos entre canales reparte la selección por turnos entre canales privados previamente guardados. Cada archivo va a un único canal. No se modifica el destino de los respaldos periódicos. Mantén la app abierta durante el reparto.
- El respaldo al detectar cambios es opcional y se suma al periódico. Android decide el momento según los permisos, la batería y la red. Para activarlo selecciona primero las carpetas.
- La ventana flotante se inicia desde Pantalla completa en videos no privados y requiere soporte del dispositivo. Usa los controles del reproductor para ajustar la velocidad. Se recuerda la posición de videos sin terminar.
- Transferencias muestra las últimas 60 operaciones registradas por destino desde esta versión. Las entradas privadas, eliminadas o en papelera se ocultan. El historial se guarda cifrado en este dispositivo.
- Desde Almacenamiento y recuperación puedes configurar uno o dos bloques en vuelo según la red y memoria, los límites medios por bloque, el tiempo de bloqueo y el aviso diario de actualizaciones. El bloqueo admite la credencial de pantalla de Android. La copia .nxs de preferencias usa la clave de la bóveda y no reemplaza el respaldo de esa clave. No incluye la sesión, las carpetas, los permisos ni los canales. Tras importarla, reabre la aplicación y confirma los horarios.
- Las notificaciones de nuevas versiones dependen de que haya una publicación estable de GitHub con un APK de distribución. La app verifica la descarga y abre el instalador solo por solicitud del usuario.

## NexaDrive 0.7.0

### Sincronización y recuperación

En Almacenamiento y recuperación puedes activar Sincronizar dispositivos en red sin límite. Android programa una consulta incremental aproximadamente cada 30 minutos y una revisión completa cada seis horas en el destino activo. Los cambios de favoritos se guardan en el manifiesto cifrado del archivo. Usa Sincronización completa para ver cambios en fotos antiguas sin esperar. Los favoritos de versiones anteriores siguen siendo locales hasta editar la copia.

Copiar a Telegram sube una instantánea cifrada del índice al canal activo. No duplica los originales. Recuperar copia comprueba la cuenta, el canal, la clave y los mensajes disponibles antes de incorporar entradas faltantes. Los mensajes desaparecidos no se reconstruyen desde el índice. Si faltan registros por daños de cifrado locales, se intenta recuperar el índice desde los manifiestos. Conserva una copia independiente y la clave fuera del teléfono.

Nube → Descargar biblioteca requiere una carpeta con acceso persistente. Se guarda la selección y el avance por cuenta y destino. Para continuar, usa Reanudar descarga. Si se interrumpió la escritura de un archivo se verifica su contenido antes de decidir si hace falta otra copia. El proveedor puede conservar un archivo parcial. Cerrar lote abandona el avance sin eliminar archivos del teléfono.

Toca un archivo en Nube para ver sus acciones. Elegir original y reparar la nube compara el SHA-256 antes de subir los bloques que falten o estén dañados. Se necesita un manifiesto legible. Un corte antes de confirmar el nuevo manifiesto puede dejar bloques sin referencia.

### Fotos y archivos

- En Colecciones, Calendario abre una fecha y Capturas filtra por álbum o nombre. Selecciona dos fotos para comparar. Las imágenes remotas usan sus miniaturas disponibles. Proteger álbum mueve las copias actuales del álbum a Privada, previa autenticación. Las fotos nuevas no se protegen automáticamente. La galería del sistema mantiene los originales.
- El widget de inicio muestra solo la miniatura elegida expresamente en Fotos → Widget. La imagen queda visible incluso con la app bloqueada. En Ajustes puedes quitarla.
- Compartir copia descifrada solicita el destino a Android. Se usa un archivo temporal interno durante diez minutos. Los lectores muestran PDF con zoom, texto o JSON hasta 131072 caracteres, las primeras 500 entradas de un ZIP sin extraerlas y audio compatible.
- Escanear a PDF abre la cámara y guarda una página en escala de grises con contraste ajustado en Rust. No se reconoce el texto. Elige el destino del PDF con el selector de Android.
- Apariencia permite cambiar el tema y el color. Los accesos del icono abren colecciones, búsqueda, transferencias y nube. Android decide la frecuencia de pantalla y la disponibilidad de la microSD.
- Historial y canales muestra tamaños registrados al actualizar el índice, sin consultar otros canales. Las notificaciones de transferencia requieren activación y permiso. Pausar actúa entre bloques. Los reintentos de cola tienen espera progresiva y se respeta la espera indicada por Telegram en la sesión.

## Recuperación al iniciar sesión en 0.7.1

Actualiza sobre tu instalación existente. Al autenticarte por primera vez con esta versión se conserva tu clave anterior y se vincula al ID de la cuenta verificada por TDLib. El vínculo local se guarda cifrado con Android Keystore. Al cerrar sesión se conservan la clave y los destinos vinculados, salvo que marques «Olvidar vínculo en este teléfono». El cierre de sesión elimina las credenciales de API y el índice local. La reinstalación o el borrado de datos puede hacer perder el vínculo local.

Para utilizar otro teléfono, abre Ajustes → Recuperación con Telegram → Vincular con Telegram en el dispositivo que ya abre tus archivos. Confirma con la credencial del dispositivo. Comprueba el aviso de verificación antes de cerrar sesión. La opción envía un documento NexaDriveRecoveryV1 a Mensajes guardados con la clave de la bóveda y los identificadores de los destinos. Repite la operación al agregar o cambiar canales. Cada vinculación crea un mensaje nuevo. Para retirar las copias remotas elimina esos documentos desde Telegram después de guardar la clave independiente.

El documento se cifra con una clave derivada del API Hash personal, el API ID y la cuenta. Telegram conoce las credenciales de API. Esto reduce la independencia del cifrado respecto al proveedor. Si compartes las credenciales de API, utiliza únicamente la opción local. Guarda la clave original por separado. El número de teléfono por sí solo no permite descifrar los datos.

En otro teléfono configura el mismo API ID y API Hash e inicia sesión en la misma cuenta. Sin vínculo local, la aplicación busca la copia compatible en Mensajes guardados. Si falta o la búsqueda falla, vuelve a intentarlo o introduce tu clave original y selecciona tus canales. No crees otra bóveda para recuperar una existente.

Al iniciar sesión la aplicación abre el índice local y revisa en segundo plano los manifiestos de Mensajes guardados y de cada canal vinculado. Los índices permanecen separados por destino. No descarga todos los originales ni purga la papelera durante este proceso. Para repetir la revisión usa Ajustes → Recuperar todos los índices. Solo se recuperan mensajes accesibles que sigan en Telegram.

## Inicio con Telegram en 0.7.2

Tras configurar la API personal, introduce tu teléfono. Para México puedes escribir los diez dígitos nacionales. Para otros países incluye + y el prefijo internacional. Comprueba el número y solicita el código una sola vez.

NexaDrive presenta el método de entrega que comunica TDLib. Si indica Telegram, abre el chat de servicio en una sesión ya iniciada. Telegram elige si ofrece un segundo método y cuánto debes esperar. El reenvío es manual. Las verificaciones por correo y contraseña en dos pasos se muestran si se solicitan. No se leen SMS ni se guardan los códigos o contraseñas en las preferencias de NexaDrive. La clave de recuperación de archivos es independiente del código temporal de acceso.


## Guía de la versión 0.8.0

Actualiza todos tus dispositivos antes de usar 90 días o Sin límite. Las versiones antiguas pueden interpretar plazos desconocidos como 30 días. Los cambios de plazo solo afectan a nuevas eliminaciones. Vaciar papelera actúa sobre todas las entradas de la papelera del destino activo, incluso si hay un filtro, y pide escribir la cantidad. Nunca elimina originales del teléfono.

El respaldo automático comprueba el índice y las exclusiones del destino antes de procesar el lote. Las nuevas eliminaciones definitivas dejan un registro NX1/excluded con cuenta, destino, fecha, tamaño y SHA-256 cifrados. Si borras ese registro desde Telegram, una instalación nueva puede volver a subir ese contenido. La protección se aplica por destino tras sincronizar. Una carga manual posterior al borrado puede volver a guardar la foto. No hay bloqueo distribuido para dos cargas exactamente simultáneas.

El indicador alrededor del avatar refleja el avance del lote de fotos o de la transferencia individual. En Almacenamiento y recuperación, Diagnóstico muestra la red, el estado de TDLib, la cola, la verificación y los tiempos guardados. Comprobar destino vuelve a revisar el acceso actual. Índice diario es opcional. Usa una red sin límite y el destino activo. Guarda una instantánea si hay cambios y verifica el manifiesto y la suma SHA-256 de las partes descargadas. Las instantáneas antiguas se conservan. Las portadas de copias en la nube se recuperan si el álbum todavía no tiene portada local.

Mostrar en el selector de Android se activa expresamente en ese mismo panel. Abre NexaDrive y selecciona el destino antes de buscarlo en el selector. El acceso es de solo lectura. Las aplicaciones autorizadas podrán leer el contenido descifrado de las copias elegidas y conservar sus propias copias. El proveedor excluye privados y papelera y queda deshabilitado al activar el bloqueo. La disponibilidad depende del selector de cada aplicación. Los originales se leen en bloques autenticados, sin exportar una copia completa al disco.

En Fotos, toca dos veces para ampliar y otra vez para restablecer. En pantalla completa de video arrastra verticalmente por el borde izquierdo para cambiar el brillo de esa ventana y por el derecho para ajustar el volumen multimedia. HEIC y HEVC dependen de los decodificadores del teléfono. Busca por extensión, tipo MIME o carpeta. Mantén pulsadas una o varias fotos y usa Lugar para asignar una ubicación de búsqueda local cifrada. Deja el campo vacío para quitarla. No se consulta ningún servicio de mapas.

Para archivos nuevos grandes se usan bloques de 4 MiB cuando el motor reduce el paralelismo y de 8 MiB en condiciones normales. Los archivos antiguos conservan su tamaño de bloque original. El motor Rust omite la compresión redundante en bloques reconocidos como formatos ya comprimidos. Se mantienen el cifrado de cada bloque, la caché cifrada, la verificación de archivos completos y los controles de red y carga del sistema.


## Carpetas en 0.8.1

Abre Colecciones o Ajustes. NexaDrive consulta en segundo plano las carpetas con fotos o videos que Android permite leer. Toca Elegir respaldo y busca por nombre, ruta, almacenamiento interno o externo. Una carpeta con fotos y videos aparece una sola vez. La misma ruta en dos memorias conserva dos selecciones independientes.

Al agregar archivos, la lista se actualiza mientras la pantalla está abierta y al volver a la app. La selección permanece intacta aunque retires la microSD. Marcar visibles y Desmarcar visibles solo cambian las filas filtradas. Las carpetas nuevas empiezan sin marcar. Guardar selección aplica los cambios y conserva el horario configurado. Volver descarta los cambios pendientes.

Si Android limita el acceso, usa Dar acceso o Permisos en el selector. No se enumeran carpetas vacías, ocultas ni directorios ajenos a la biblioteca multimedia. Para documentos usa Ajustes → Otras carpetas → Agregar carpeta.

## 0.9.0

- En Fotos toca una imagen para ocultar o mostrar los controles. Toca dos veces para ampliar. Los videos locales y los nuevos respaldos con duración disponible muestran el tiempo.
- En Colecciones abre Calendario para ver los días con fotos. Las flechas saltan entre meses con contenido. En Buscar puedes combinar nombre, fecha, formato o lugar registrado con el filtro de tamaño.
- Selecciona copias de la nube y elige Álbum para crear rutas como Viajes/México. El álbum superior incluye sus subálbumes. Archivar solo cambia la visibilidad en Fotos. Las copias siguen accesibles en Colecciones y Buscar. Para protegerlas utiliza Privada.
- En Ajustes elige fotos, videos o ambos para el respaldo automático. El horario y la detección de cambios dependen de Android. Las carpetas recién detectadas necesitan selección explícita. Los filtros se aplican al respaldo de la galería, sin alterar cargas manuales ni tareas de documentos.
- Comprobar clave y destino verifica la copia de recuperación en Mensajes guardados sin reemplazarla. Conserva tu clave y credenciales de API independientemente.
- El instalador muestra el progreso para nuevas versiones estables publicadas con su archivo de verificación. Las compilaciones de Actions no se publican automáticamente.

## 0.9.2 · Recuperación de índices

Al abrir la bóveda y al seleccionar un canal se revisa el índice de Telegram. Ajustes → Recuperación con Telegram muestra el resultado de cada destino. Reintentar pendientes revisa solo los que faltan en esta sesión. Recuperar todos los índices vuelve a revisar todos los canales registrados y Mensajes guardados.

Los avances se cifran y se separan del índice visible por cuenta, destino y clave. Al reintentar se vuelve a recorrer el historial y solo se reutilizan registros cuya revisión e identificador remoto coinciden. Una interrupción no adelanta la marca de sincronización. Se reintentan las lecturas ante fallos transitorios y se respeta la espera indicada por Telegram.

Si falta una parte o falla la autenticación de una copia del índice, Recuperar copia busca una anterior. Las copias nuevas incluyen el destino, la cuenta y una suma SHA-256. Para incorporar un archivo se comprueba su manifiesto actual. Esta operación no recupera bloques borrados ni comprueba el contenido de todos los archivos. Usa Verificar integridad para revisar esos bloques. Conserva una copia independiente de la clave y de los archivos importantes.

## NexaDrive 1.0.0

- En Transferencias, Pausar detiene una carga o descarga manual entre bloques y permite trabajar en otros archivos. Reanudar valida el origen y conserva los bloques comprobados. Si el archivo ya está cerrándose puede terminar antes de la pausa. Priorizar solicita ejecución acelerada a Android según la cuota disponible. Los trabajos y las marcas de pausa sobreviven a un reinicio si Android conserva los permisos.
- En Administrar NexaDrive se puede limitar el tráfico de nuevas transferencias a redes sin límite, revisar incidencias y consultar el uso por carpeta. Las vistas previas siguen pudiendo usar datos. Las descargas usan uno o dos bloques en paralelo según la memoria y la red.
- Copiar a Telegram conserva el formato completo. Copia incremental y el respaldo diario opcional crean una versión con referencias directas a bloques verificados y solo suben los nuevos o modificados. La primera copia incremental crea su propia base. Las partes compartidas se deben conservar. El historial por fecha permite incorporar las referencias que falten de una versión concreta. Siempre prevalecen los manifiestos actuales de Telegram y la papelera. No se deshacen cambios de nombre ni se recuperan mensajes borrados.
- En Colecciones → Recuerdos se muestran portadas por año para esta fecha. La galería incluye transiciones, precarga local limitada, miniaturas de mayor resolución para nuevos respaldos y datos de cámara cuando están disponibles. En Ajustes se puede activar el inicio de video silenciado. La vista usa el ajuste de frecuencia disponible del dispositivo.
- Las pruebas sintéticas verifican paginación, búsqueda y agrupación de 10 000 y 50 000 registros. No miden la velocidad de una biblioteca real. El visor sigue validando los archivos remotos con Telegram. No hay una modalidad de acceso sin conexión.

## 1.0.1 · Navegación

En el visor de fotos abre los tres puntos y elige Presentación para recorrer las fotos siguientes. La presentación omite los videos. Para detenerla toca Detener o usa el mismo menú. El símbolo de reproducción de las miniaturas identifica videos.

Ajustes agrupa las opciones en Biblioteca, Protección y Aplicación. La clave y la revisión de destinos se encuentran en Recuperación. Las copias del índice y el historial por fecha se encuentran en Índices y versiones.

En Nube, abre el menú superior para cambiar de carpeta, consultar el almacenamiento o descargar la biblioteca. Toca el nombre o los tres puntos de un archivo para descargarlo, compartirlo, editar sus datos o moverlo a la papelera de Telegram.
