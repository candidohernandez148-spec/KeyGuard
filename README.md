# KeyGuard · TikTok sin anuncios en el feed

KeyGuard aplica **Feed filter** de [HushFeed 0.88.0](https://github.com/SysAdminDoc/HushFeed/releases/tag/v0.88.0) con [Morphe Desktop 2.7.0](https://github.com/MorpheApp/morphe-desktop/releases/tag/v2.7.0). Usa `--exclusive` para excluir los demás parches opcionales, incluido el de comentarios. Morphe incorpora las dependencias internas de ajustes y extensión compartida. El filtro incluye otras opciones que vienen desactivadas. Si ya tenías ajustes guardados, revísalos en Hushfeed → Feed filter y deja solo **Remove ads**.

El filtro reconoce marcas de publicidad en publicaciones. Puede omitir promociones sin marcar o filtrar colaboraciones pagadas. Solo actúa dentro de TikTok.

## En computadora

1. Instala Python 3.11 o superior y Java 21 o superior. Descarga este repositorio y abre una terminal en su carpeta.
2. Consigue el [APK original global de TikTok 48.2.1](https://www.apkmirror.com/apk/tiktok-pte-ltd/tik-tok-including-musical-ly/tiktok-videos-shop-live-48-2-1-release/) de tipo APK, arm64-v8a + armeabi-v7a, nodpi, versión 2024802010. El programa verifica su SHA-256 y rechaza variantes distintas, incluidos los archivos .apkm.
3. Ejecuta `python3 keyguard.py "/ruta/a/TikTok.apk"` o en Windows `py keyguard.py "C:\Descargas\TikTok.apk"`.
4. Copia **TikTok-48.2.1-KeyGuard.apk** desde la carpeta del original a tu teléfono. Conserva la clave de firma de Morphe para actualizar en el futuro.

El programa descarga el paquete completo de parches y la herramienta desde sus publicaciones oficiales, verifica sus SHA-256 y selecciona exclusivamente Feed filter. El APK se procesa localmente. No subas el APK ni claves de firma al repositorio.

## Directamente en Android

1. Instala [Morphe Manager 2.11.0 o posterior](https://github.com/MorpheApp/morphe-manager/releases) y descarga el BUNDLE .apkm de la misma versión global de TikTok.
2. Importa el [paquete 0.88.0](https://github.com/SysAdminDoc/HushFeed/releases/download/v0.88.0/patches-0.88.0.mpp) como fuente local. Selecciona el archivo original de TikTok.
3. Desmarca la selección predeterminada y activa únicamente **Feed filter**. Conserva sus dependencias automáticas. Aplica el parche.

## Antes de instalar

Guarda los borradores fuera de TikTok. Si tienes la versión de Google Play, la firma es distinta y deberás desinstalarla antes de instalar la modificada. La desinstalación borra los datos locales. Instala solo si confías en los proyectos que modifican el APK.

## Pruebas

`python3 -m unittest -v` verifica el rechazo de entradas incorrectas, la selección exclusiva y la conservación de archivos con Morphe simulado. Para la prueba real, instala el resultado, abre Ajustes y privacidad → Hushfeed → Feed filter y comprueba que solo esté activo el bloqueo de anuncios. Revisa el feed Para ti y el informe del filtro.

[Implementación de AdsFilter en HushFeed (GPLv3)](https://github.com/SysAdminDoc/HushFeed/blob/v0.88.0/extensions/tiktok/src/main/java/app/morphe/extension/tiktok/feedfilter/AdsFilter.java). Este repositorio contiene el lanzador y sus pruebas. No incluye TikTok ni los binarios de terceros.
