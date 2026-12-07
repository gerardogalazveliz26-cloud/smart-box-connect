' Busca la activacion de este equipo en activaciones/<id>.json
' (misma logica que Activation.fetch() de la app Android).
' result.status: "found" | "notfound" | "error"
sub init()
    m.top.functionName = "run"
end sub

sub run()
    cfg = NxConfig()
    code = NxDeviceCode()
    res = { status: "error", message: "", payload: invalid, config: invalid }

    if m.top.withConfig then res.config = loadConfig(cfg)

    path = "activaciones/" + NxFileId(code) + ".json"
    api = "https://api.github.com/repos/" + cfg.owner + "/" + cfg.repo + "/contents/" + path + "?ref=" + cfg.branch
    raw = "https://raw.githubusercontent.com/" + cfg.owner + "/" + cfg.repo + "/" + cfg.branch + "/" + path + "?t=" + NxNowSec().ToStr()

    body = ""
    r = NxHttp("GET", api, "", cfg.timeoutMs, { "Accept": "application/vnd.github.raw+json", "X-GitHub-Api-Version": "2022-11-28" })
    if r.code = 404
        res.status = "notfound"
        m.top.result = res
        return
    else if r.code = 200 and r.body <> ""
        body = r.body
    end if

    ' Limite de la API de GitHub o sin respuesta: se usa el CDN
    if body = ""
        r2 = NxHttp("GET", raw, "", cfg.timeoutMs, { "Cache-Control": "no-cache" })
        if r2.code = 404
            res.status = "notfound"
            m.top.result = res
            return
        else if r2.code = 200 and r2.body <> ""
            body = r2.body
        else
            res.message = "Sin conexion"
            m.top.result = res
            return
        end if
    end if

    ' Si el archivo no cambio, se reutiliza la activacion ya descifrada
    bodyHash = NxSha256Hex(body)
    if bodyHash = NxRegRead("lastbody")
        cached = ParseJson(NxRegRead("payload"))
        if type(cached) = "roAssociativeArray"
            res.status = "found"
            res.payload = cached
            m.top.result = res
            return
        end if
    end if

    m.top.progress = "Leyendo activacion... (la primera vez puede tardar hasta un minuto)"
    plain = NxDecryptActivation(body, code)
    payload = invalid
    if plain <> invalid then payload = NxParsePayload(plain)
    if payload = invalid
        res.message = "No se pudo leer la activacion"
        m.top.result = res
        return
    end if

    NxRegWrite("lastbody", bodyHash)
    res.status = "found"
    res.payload = payload
    m.top.result = res
end sub

' Datos remotos (WhatsApp y textos de prueba) de updates/nexumid-config.json
function loadConfig(cfg as Object) as Dynamic
    r = NxHttp("GET", cfg.configUrl + "?t=" + NxNowSec().ToStr(), "", cfg.timeoutMs)
    if r.code <> 200 then return invalid
    o = ParseJson(r.body)
    if type(o) <> "roAssociativeArray" then return invalid
    return {
        whatsapp: NxStr(o.whatsapp)
        trialTitle: NxStr(o.trialTitle)
        trialText: NxStr(o.trialText)
    }
end function
