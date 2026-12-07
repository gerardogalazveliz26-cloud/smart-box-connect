' Descarga categorias y canales en vivo de la lista Xtream activa
' (mismas acciones que XtreamApi.kt: get_live_categories / get_live_streams)
sub init()
    m.top.functionName = "run"
end sub

sub run()
    cfg = NxConfig()
    l = m.top.list
    root = CreateObject("roSGNode", "ContentNode")
    favCat = root.createChild("ContentNode")
    favCat.title = "Favoritos"

    r = loadXtream(l, root, cfg)
    if r.ok then restoreFavorites(root, favCat)

    m.top.content = root
    m.top.result = r
end sub

function loadXtream(l as Object, root as Object, cfg as Object) as Object
    base = NxNormBase(NxStr(l.server))
    user = NxStr(l.user)
    pass = NxStr(l.pass)
    if base = "" or user = "" then return { ok: false, total: 0, message: "La lista asignada no tiene datos completos." }

    x = CreateObject("roUrlTransfer")
    eu = x.Escape(user)
    ep = x.Escape(pass)
    api = base + "/player_api.php?username=" + eu + "&password=" + ep

    catMap = CreateObject("roAssociativeArray")
    r1 = NxHttp("GET", api + "&action=get_live_categories", "", cfg.playlistTimeoutMs)
    if r1.code < 0 then return { ok: false, total: 0, message: "No se pudo conectar al servidor de canales." }
    if r1.code = 401 or r1.code = 403 then return { ok: false, total: 0, message: "El servidor de canales rechazo la cuenta (revisa usuario y clave en el panel)." }
    cats = ParseJson(r1.body)
    if type(cats) = "roArray"
        for each c in cats
            id = NxStr(NxPick(c, ["category_id"]))
            if id <> ""
                node = root.createChild("ContentNode")
                node.title = NxStr(NxPick(c, ["category_name"]))
                if node.title = "" then node.title = "Categoria " + id
                catMap[id] = node
            end if
        end for
    end if

    r2 = NxHttp("GET", api + "&action=get_live_streams", "", cfg.playlistTimeoutMs)
    if r2.code < 0 then return { ok: false, total: 0, message: "No se pudo descargar la lista de canales." }
    streams = ParseJson(r2.body)
    if type(streams) <> "roArray" then return { ok: false, total: 0, message: "El servidor de canales no entrego canales para esta cuenta (puede estar vencida)." }

    other = invalid
    total = 0
    for each s in streams
        id = NxStr(NxPick(s, ["stream_id"]))
        if id <> ""
            cid = NxStr(NxPick(s, ["category_id"]))
            cat = invalid
            if cid <> "" then cat = catMap[cid]
            if cat = invalid
                if other = invalid
                    other = root.createChild("ContentNode")
                    other.title = "Sin categoria"
                end if
                cat = other
            end if
            ch = cat.createChild("ContentNode")
            url = base + "/live/" + eu + "/" + ep + "/" + id + "." + cfg.liveExt
            name = NxStr(NxPick(s, ["name"]))
            if name = "" then name = "Canal " + id
            NxFillChannel(ch, name, url, NxStr(NxPick(s, ["stream_icon"])))
            total = total + 1
            if total >= cfg.maxChannels then exit for
        end if
    end for

    ' Quita categorias vacias (menos Favoritos, que es la 0)
    i = root.getChildCount() - 1
    while i > 0
        if root.getChild(i).getChildCount() = 0 then root.removeChildIndex(i)
        i = i - 1
    end while

    if total = 0 then return { ok: false, total: 0, message: "El servidor no tiene canales en vivo para esta cuenta." }
    return { ok: true, total: total, message: "" }
end function

sub restoreFavorites(root as Object, favCat as Object)
    favs = NxLoadFavs()
    if favs.Count() = 0 then return
    added = CreateObject("roAssociativeArray")
    added.SetModeCaseSensitive()
    for i = 1 to root.getChildCount() - 1
        cat = root.getChild(i)
        for j = 0 to cat.getChildCount() - 1
            ch = cat.getChild(j)
            u = ch.url
            if favs.DoesExist(u)
                ch.nxFav = true
                if not added.DoesExist(u)
                    favCat.appendChild(NxCopyChannel(ch))
                    added[u] = true
                end if
            end if
        end for
    end for
end sub
