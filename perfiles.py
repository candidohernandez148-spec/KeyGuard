"""Perfiles locales para Morphe Desktop 2.7.0 y HushFeed 0.88.0."""
import unicodedata

MODOS = ("normal", "limpio", "siguiendo")


def perfil(modo, palabras=(), contador=False):
    if modo not in MODOS:
        raise ValueError("Modo desconocido")
    filtros = {}
    parches = {"Feed filter": filtros}
    if modo != "normal":
        filtros.update(remove_ads=True, hide_paid_partnership=True,
                       hide_live=True, hide_live_replays=True, hide_shop=True,
                       hide_ai_generated=True)
        parches["Hide already seen videos"] = {"hide_seen_videos": True}
    if modo == "siguiendo":
        filtros["following_latest_first"] = True
        parches["Feed tab navigation"] = {"start_page": "following"}
    if contador:
        filtros["feed_filter_count_pill"] = True
    reglas = {}
    for entrada in palabras:
        palabra = unicodedata.normalize("NFC", entrada.strip())
        if (not palabra or palabra == "#" or len(palabra) > 160
                or any(c in palabra for c in ',"=\r\n\0') or palabra.startswith("@")):
            raise ValueError("Usa una palabra, frase o hashtag por --bloquear, sin comas, comillas ni =.")
        reglas.setdefault(palabra.casefold(), palabra)
    if reglas:
        lista = ",".join(reglas.values())
        if len(lista) > 2000:
            raise ValueError("Máximo 2000 caracteres en la lista")
        filtros["blocked_caption_words"] = lista
    return parches


def opciones(parches):
    args = []
    for nombre, ajustes in parches.items():
        args.extend(["-e", nombre])
        for clave, valor in ajustes.items():
            if isinstance(valor, bool):
                valor = str(valor).lower()
            args.append(f"-O{clave}={valor}")
    return args
