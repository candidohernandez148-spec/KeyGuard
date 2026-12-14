# KeyGuard para TikTok 48.2.1

Perfiles locales de filtrado para Android. No se envía el historial a KeyGuard ni se modifican las preferencias de recomendación de la cuenta. El APK utiliza [HushFeed 0.88.0](https://github.com/SysAdminDoc/HushFeed/releases/tag/v0.88.0) y [Morphe Desktop 2.7.0](https://github.com/MorpheApp/morphe-desktop/releases/tag/v2.7.0).

| Modo | Opciones iniciales |
| --- | --- |
| normal | Feed filter con su bloqueo de anuncios predeterminado |
| limpio (predeterminado) | Anuncios, colaboraciones pagadas, Shop, LIVE, repeticiones de LIVE, IA etiquetada y videos ya vistos |
| siguiendo | Limpio más apertura en Siguiendo y orden reciente. Con el paquete propio también filtra autores no seguidos en esa pestaña |

Las palabras y hashtags se comparan con la descripción del video. El contador opcional incluye todos los motivos de filtrado. La detección de repetidos usa el registro local de visualizaciones de HushFeed desde que se activa. Los filtros dependen de los datos recibidos y pueden dejar pasar recomendaciones.

## En computadora

Usa Python 3.11 o posterior y Java 21. Desde la carpeta del proyecto puedes revisar el perfil sin descargar nada.

```sh
python3 keyguard.py --ver --modo limpio --bloquear "#ventas" --contador
```

Consigue el [APK global de TikTok 48.2.1](https://www.apkmirror.com/apk/tiktok-pte-ltd/tik-tok-including-musical-ly/tiktok-videos-shop-live-48-2-1-release/) arm64-v8a + armeabi-v7a, nodpi, código 2024802010. Usa un APK original, no un paquete .apkm. Elige un solo comando por compilación.

```sh
python3 keyguard.py TikTok.apk --modo limpio --bloquear "#ventas" --bloquear "oferta flash"
python3 keyguard.py TikTok.apk --modo normal
python3 keyguard.py TikTok.apk --modo siguiendo --contador
```

Se comprueban los SHA-256 del APK y de las descargas. La salida TikTok-48.2.1-KeyGuard.apk queda junto al original. Mueve la salida anterior antes de repetir. Conserva la clave de Morphe para actualizar. Las palabras quedan en los ajustes iniciales del APK y pueden aparecer en el historial de comandos. Evita usar datos sensibles.

## Filtro propio para Siguiendo

El paquete estándar abre Siguiendo sin comprobar la relación con el autor. Para añadir la regla Java de KeyGuard necesitas Git, JDK 21, Android SDK (ANDROID_HOME) y las variables GITHUB_ACTOR y GITHUB_TOKEN con lectura de paquetes para las dependencias Morphe. No guardes credenciales en el repositorio.

```sh
python3 construir.py
python3 keyguard.py TikTok.apk --modo siguiendo --propio
```

El constructor obtiene una copia temporal de [HushFeed GPLv3](https://github.com/SysAdminDoc/HushFeed/tree/a756b5586d4c3ebd3cec038fd1f93df8c9f83743), comprueba la revisión y añade KeyGuardFollowing al procesamiento de FollowFeedList. Usa --propio solo con el archivo KeyGuard-0.88.0.mpp que hayas compilado tú. El paquete contiene el catálogo de HushFeed. El lanzador selecciona exclusivamente los parches de cada perfil y sus dependencias.

La regla se activa al elegir Siguiendo como página inicial. Descarta el estado numérico 0 y conserva seguidores mutuos, seguidos y estados desconocidos. No filtra por relación en búsquedas, perfiles ni Para ti. Cambia la página inicial y reinicia para desactivarla. El código propio depende de la extensión HushFeed. No es un motor independiente.

## Desde Android

En [Morphe Manager 2.11.0 o posterior](https://github.com/MorpheApp/morphe-manager/releases) importa el [paquete estándar](https://github.com/SysAdminDoc/HushFeed/releases/download/v0.88.0/patches-0.88.0.mpp) o la compilación propia y elige el BUNDLE .apkm global 48.2.1. Desmarca la selección inicial. Activa Feed filter para Normal, añade Hide already seen videos para Limpio y además Feed tab navigation para Siguiendo. Conserva las dependencias. Configura manualmente las opciones de la tabla en Hushfeed → Feed filter y Feed tabs. Seleccionar el parche por sí solo no activa todas las opciones.

**Antes de instalar**, guarda tus borradores fuera de TikTok. Si desinstalas la versión oficial por conflicto de firma perderás los datos locales. Una actualización conserva ajustes anteriores, que tienen prioridad sobre los valores iniciales. Revisa los interruptores tras cambiar de modo.

## Verificación

Ejecuta `python3 -m unittest -v` con JDK 21 y Python 3.11+. Las pruebas usan dobles de Morphe y de las clases de TikTok. Para verificar en Android, prueba videos vistos, una etiqueta bloqueada, una cuenta seguida y otra no seguida. Comprueba que los perfiles y búsquedas sigan accesibles. GitHub Actions intenta compilar el paquete sin subir el APK de TikTok.
