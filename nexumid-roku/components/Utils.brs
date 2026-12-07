' ============================================================
'  Utilidades compartidas NexumID IPTV (Roku)
'  Incluye la activacion compatible con Activation.kt / panel:
'  codigo del equipo, id del archivo, PBKDF2-SHA256 y AES-256-GCM.
' ============================================================

function NxIsNull(v as Dynamic) as Boolean
    t = type(v)
    return t = "Invalid" or t = "roInvalid" or t = "<uninitialized>"
end function

function NxStr(v as Dynamic) as String
    t = type(v)
    if t = "roString" or t = "String" then return v
    if t = "roInt" or t = "roInteger" or t = "Integer" or t = "LongInteger" or t = "roLongInteger" then return v.ToStr()
    if t = "roBoolean" or t = "Boolean"
        if v then return "true"
        return "false"
    end if
    if t = "roFloat" or t = "Float" or t = "Double" or t = "roDouble" then return Str(v).Trim()
    return ""
end function

' Convierte una cadena de digitos en entero (sin perder precision como Val)
function NxDigitsToInt(s as String) as Integer
    n = 0
    for i = 1 to Len(s)
        c = Asc(Mid(s, i, 1)) - 48
        if c < 0 or c > 9 then return n
        n = n * 10 + c
    end for
    return n
end function

' Devuelve el primer valor existente de una lista de claves posibles
function NxPick(obj as Dynamic, keys as Object) as Dynamic
    if type(obj) <> "roAssociativeArray" then return invalid
    for each k in keys
        if obj.DoesExist(k)
            v = obj[k]
            if not NxIsNull(v) then return v
        end if
    end for
    return invalid
end function

' ---------------- Registro (almacenamiento local) ----------------
function NxRegRead(key as String) as String
    sec = CreateObject("roRegistrySection", "nexumid")
    if sec.Exists(key) then return sec.Read(key)
    return ""
end function

sub NxRegWrite(key as String, value as String)
    sec = CreateObject("roRegistrySection", "nexumid")
    sec.Write(key, value)
    sec.Flush()
end sub

sub NxRegDelete(key as String)
    sec = CreateObject("roRegistrySection", "nexumid")
    if sec.Exists(key) then sec.Delete(key)
    sec.Flush()
end sub

' ---------------- Hash ----------------
function NxSha256Hex(text as String) as String
    ba = CreateObject("roByteArray")
    ba.FromAsciiString(text)
    d = CreateObject("roEVPDigest")
    d.Setup("sha256")
    return LCase(d.Process(ba))
end function

' ---------------- Codigo del equipo ----------------
function NxDeviceId() as String
    di = CreateObject("roDeviceInfo")
    return di.GetChannelClientId()
end function

' Codigo de 10 caracteres, mismo alfabeto y metodo que Activation.kt
' (derivado del identificador del equipo: se conserva al reinstalar).
function NxDeviceCode() as String
    saved = NxRegRead("devcode")
    if Len(saved) = 10 then return saved
    alphabet = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"
    code = ""
    id = NxDeviceId()
    if Len(id) >= 8
        hb = CreateObject("roByteArray")
        hb.FromHexString(NxSha256Hex("nexumid-equipo:roku:" + id))
        for i = 0 to 9
            code = code + Mid(alphabet, (hb[i] and 255) mod 32 + 1, 1)
        end for
    else
        for i = 0 to 9
            code = code + Mid(alphabet, Rnd(32), 1)
        end for
    end if
    NxRegWrite("devcode", code)
    return code
end function

function NxDisplayCode(code as String) as String
    return "NX-" + Left(code, 5) + "-" + Mid(code, 6)
end function

' Nombre del archivo en activaciones/ (igual que fileId() en la app y el panel)
function NxFileId(code as String) as String
    return Left(NxSha256Hex("nexumid-activacion:" + code), 32)
end function

' ---------------- HTTP (solo desde Tasks) ----------------
function NxHttp(method as String, url as String, body as String, timeoutMs as Integer, headers = invalid as Dynamic) as Object
    result = { code: -1, body: "" }
    req = CreateObject("roUrlTransfer")
    port = CreateObject("roMessagePort")
    req.SetMessagePort(port)
    req.SetUrl(url)
    if LCase(Left(url, 5)) = "https"
        req.SetCertificatesFile("common:/certs/ca-bundle.crt")
        req.InitClientCertificates()
    end if
    req.EnableEncodings(true)
    req.RetainBodyOnError(true)
    req.AddHeader("User-Agent", "NexumID-IPTV-Roku/1.1")
    if type(headers) = "roAssociativeArray"
        for each k in headers
            req.AddHeader(k, headers[k])
        end for
    end if

    started = false
    if method = "POST"
        req.AddHeader("Content-Type", "application/json")
        started = req.AsyncPostFromString(body)
    else
        started = req.AsyncGetToString()
    end if
    if not started then return result

    msg = wait(timeoutMs, port)
    if type(msg) = "roUrlEvent"
        result.code = msg.GetResponseCode()
        s = msg.GetString()
        if not NxIsNull(s) then result.body = s
    else
        req.AsyncCancel()
        result.code = -2
    end if
    return result
end function

' ---------------- Cifrado (compatible con WebCrypto del panel) ----------------

' PBKDF2-HMAC-SHA256, 32 bytes de salida (un solo bloque)
function NxPbkdf2(password as String, salt as Object, iterations as Integer) as Object
    pw = CreateObject("roByteArray")
    pw.FromAsciiString(password)
    hmac = CreateObject("roHMAC")
    if hmac.Setup("sha256", pw) <> 0 then return invalid

    msg = CreateObject("roByteArray")
    msg.Append(salt)
    msg.Push(0)
    msg.Push(0)
    msg.Push(0)
    msg.Push(1)
    u = hmac.Process(msg)
    t = []
    for i = 0 to 31
        t.Push(u[i] and 255)
    end for

    ' XOR acumulado: a xor b = (a or b) - (a and b)
    for n = 2 to iterations
        u = hmac.Process(u)
        ' (desenrollado para que sea mas rapido en equipos Roku antiguos)
        a = t[0] : b = u[0] and 255 : t[0] = (a or b) - (a and b)
        a = t[1] : b = u[1] and 255 : t[1] = (a or b) - (a and b)
        a = t[2] : b = u[2] and 255 : t[2] = (a or b) - (a and b)
        a = t[3] : b = u[3] and 255 : t[3] = (a or b) - (a and b)
        a = t[4] : b = u[4] and 255 : t[4] = (a or b) - (a and b)
        a = t[5] : b = u[5] and 255 : t[5] = (a or b) - (a and b)
        a = t[6] : b = u[6] and 255 : t[6] = (a or b) - (a and b)
        a = t[7] : b = u[7] and 255 : t[7] = (a or b) - (a and b)
        a = t[8] : b = u[8] and 255 : t[8] = (a or b) - (a and b)
        a = t[9] : b = u[9] and 255 : t[9] = (a or b) - (a and b)
        a = t[10] : b = u[10] and 255 : t[10] = (a or b) - (a and b)
        a = t[11] : b = u[11] and 255 : t[11] = (a or b) - (a and b)
        a = t[12] : b = u[12] and 255 : t[12] = (a or b) - (a and b)
        a = t[13] : b = u[13] and 255 : t[13] = (a or b) - (a and b)
        a = t[14] : b = u[14] and 255 : t[14] = (a or b) - (a and b)
        a = t[15] : b = u[15] and 255 : t[15] = (a or b) - (a and b)
        a = t[16] : b = u[16] and 255 : t[16] = (a or b) - (a and b)
        a = t[17] : b = u[17] and 255 : t[17] = (a or b) - (a and b)
        a = t[18] : b = u[18] and 255 : t[18] = (a or b) - (a and b)
        a = t[19] : b = u[19] and 255 : t[19] = (a or b) - (a and b)
        a = t[20] : b = u[20] and 255 : t[20] = (a or b) - (a and b)
        a = t[21] : b = u[21] and 255 : t[21] = (a or b) - (a and b)
        a = t[22] : b = u[22] and 255 : t[22] = (a or b) - (a and b)
        a = t[23] : b = u[23] and 255 : t[23] = (a or b) - (a and b)
        a = t[24] : b = u[24] and 255 : t[24] = (a or b) - (a and b)
        a = t[25] : b = u[25] and 255 : t[25] = (a or b) - (a and b)
        a = t[26] : b = u[26] and 255 : t[26] = (a or b) - (a and b)
        a = t[27] : b = u[27] and 255 : t[27] = (a or b) - (a and b)
        a = t[28] : b = u[28] and 255 : t[28] = (a or b) - (a and b)
        a = t[29] : b = u[29] and 255 : t[29] = (a or b) - (a and b)
        a = t[30] : b = u[30] and 255 : t[30] = (a or b) - (a and b)
        a = t[31] : b = u[31] and 255 : t[31] = (a or b) - (a and b)
    end for

    out = CreateObject("roByteArray")
    for each v in t
        out.Push(v)
    end for
    return out
end function

' AES-256-GCM: descifra con el modo contador (CTR) que usa GCM.
' data = texto cifrado + etiqueta de 16 bytes (formato WebCrypto).
function NxAesGcmDecrypt(key as Object, iv as Object, data as Object) as Object
    n = data.Count() - 16
    if n <= 0 or iv.Count() <> 12 then return invalid
    keyHex = key.ToHexString()
    zeroIv = "00000000000000000000000000000000"
    cipher = CreateObject("roEVPCipher")
    out = CreateObject("roByteArray")
    counter = 2
    pos = 0
    while pos < n
        blk = CreateObject("roByteArray")
        blk.Append(iv)
        blk.Push(Int(counter / 16777216) and 255)
        blk.Push(Int(counter / 65536) and 255)
        blk.Push(Int(counter / 256) and 255)
        blk.Push(counter and 255)
        ' Un bloque en CBC con IV en cero = AES directo del contador
        if cipher.Setup(true, "aes-256-cbc", keyHex, zeroIv, 0) <> 0 then return invalid
        ks = cipher.Process(blk)
        if ks = invalid or ks.Count() < 16 then return invalid
        for k = 0 to 15
            if pos + k < n
                a = data[pos + k] and 255
                b = ks[k] and 255
                out.Push((a or b) - (a and b))
            end if
        end for
        counter = counter + 1
        pos = pos + 16
    end while
    return out
end function

' Descifra un archivo de activaciones/ con el codigo del equipo.
' Guarda la clave derivada (por salt) para no repetir las 60.000 iteraciones.
function NxDecryptActivation(fileText as String, code as String) as Dynamic
    f = ParseJson(fileText)
    if type(f) <> "roAssociativeArray" then return invalid
    saltB64 = NxStr(f.salt)
    ivB64 = NxStr(f.iv)
    dataB64 = NxStr(f.data)
    if saltB64 = "" or ivB64 = "" or dataB64 = "" then return invalid
    iter = 60000
    if not NxIsNull(f.iter) then iter = NxDigitsToInt(NxStr(f.iter))
    if iter <= 0 then iter = 60000

    salt = CreateObject("roByteArray")
    salt.FromBase64String(saltB64)
    iv = CreateObject("roByteArray")
    iv.FromBase64String(ivB64)
    data = CreateObject("roByteArray")
    data.FromBase64String(dataB64)

    cacheKey = code + "|" + saltB64 + "|" + iter.ToStr()
    key = invalid
    cached = NxRegRead("kdf")
    sep = Instr(1, cached, "#")
    if sep > 0 and Left(cached, sep - 1) = cacheKey
        key = CreateObject("roByteArray")
        key.FromHexString(Mid(cached, sep + 1))
    else
        key = NxPbkdf2(code, salt, iter)
        if key = invalid then return invalid
        NxRegWrite("kdf", cacheKey + "#" + key.ToHexString())
    end if

    plain = NxAesGcmDecrypt(key, iv, data)
    if plain = invalid then return invalid
    return plain.ToAsciiString()
end function

' Interpreta el contenido descifrado: { lists:[{name,server,user,pass}], client, message, updated, expires }
function NxParsePayload(plain as String) as Dynamic
    p = ParseJson(plain)
    if type(p) <> "roAssociativeArray" then return invalid
    lists = []
    arr = p.lists
    if type(arr) = "roArray"
        for each l in arr
            if type(l) = "roAssociativeArray"
                server = NxStr(l.server).Trim()
                user = NxStr(l.user).Trim()
                pass = NxStr(l.pass).Trim()
                if user = "" and Instr(1, LCase(server), "username=") > 0
                    link = NxParseM3uLink(server)
                    if link <> invalid
                        server = link.server
                        user = link.user
                        pass = link.pass
                    end if
                end if
                base = NxNormBase(server)
                if base <> "" and user <> "" and pass <> ""
                    name = NxStr(l.name).Trim()
                    if name = "" then name = user
                    lists.Push({ name: name, server: base, user: user, pass: pass })
                end if
            end if
        end for
    end if
    return {
        lists: lists
        client: NxStr(p.client)
        message: NxStr(p.message)
        updated: NxJsonDigits(plain, "updated")
        expiresSec: NxMsToSec(NxJsonDigits(plain, "expires"))
    }
end function

' Lee un numero entero grande del JSON como texto (evita perder precision)
function NxJsonDigits(json as String, key as String) as String
    re = CreateObject("roRegex", Chr(34) + key + Chr(34) + "\s*:\s*(\d+)", "")
    mm = re.Match(json)
    if mm.Count() > 1 then return mm[1]
    return "0"
end function

function NxMsToSec(ms as String) as Integer
    if Len(ms) <= 3 then return 0
    return NxDigitsToInt(Left(ms, Len(ms) - 3))
end function

function NxNowSec() as Integer
    return CreateObject("roDateTime").AsSeconds()
end function

function NxIsExpired(expiresSec as Integer) as Boolean
    return expiresSec > 0 and NxNowSec() > expiresSec
end function

function NxFormatDate(sec as Integer) as String
    if sec <= 0 then return ""
    dt = CreateObject("roDateTime")
    dt.FromSeconds(sec)
    dt.ToLocalTime()
    d = dt.GetDayOfMonth().ToStr()
    mth = dt.GetMonth().ToStr()
    if Len(d) = 1 then d = "0" + d
    if Len(mth) = 1 then mth = "0" + mth
    return d + "-" + mth + "-" + dt.GetYear().ToStr()
end function

' ---------------- Servidores Xtream ----------------
function NxNormBase(s as String) as String
    b = s.Trim()
    if b = "" then return ""
    if LCase(Left(b, 7)) <> "http://" and LCase(Left(b, 8)) <> "https://" then b = "http://" + b
    ' deja solo esquema, host y puerto (igual que normalizeServer)
    p = Instr(9, b, "/")
    if p > 0 then b = Left(b, p - 1)
    q = Instr(1, b, "?")
    if q > 0 then b = Left(b, q - 1)
    return b
end function

function NxParseM3uLink(s as String) as Dynamic
    q = Instr(1, s, "?")
    if q = 0 then return invalid
    query = Mid(s, q + 1)
    user = ""
    pass = ""
    x = CreateObject("roUrlTransfer")
    for each part in query.Split("&")
        eq = Instr(1, part, "=")
        if eq > 0
            k = LCase(Left(part, eq - 1))
            v = x.Unescape(Mid(part, eq + 1))
            if k = "username" then user = v
            if k = "password" then pass = v
        end if
    end for
    if user = "" or pass = "" then return invalid
    return { server: NxNormBase(Left(s, q - 1)), user: user, pass: pass }
end function

' ---------------- Canales ----------------
function NxStreamFormat(u as String) as String
    lower = LCase(u)
    q = Instr(1, lower, "?")
    path = lower
    if q > 0 then path = Left(lower, q - 1)
    if Instr(1, path, ".m3u8") > 0 then return "hls"
    if Right(path, 4) = ".mp4" or Right(path, 4) = ".m4v" then return "mp4"
    if Right(path, 4) = ".mkv" then return "mkv"
    if Right(path, 4) = ".mpd" then return "dash"
    return "hls"
end function

sub NxFillChannel(ch as Object, title as String, url as String, logo as String)
    ch.title = title
    ch.url = url
    ch.streamFormat = NxStreamFormat(url)
    ch.Live = true
    ch.addFields({ nxFav: false })
    if logo <> ""
        ch.HDPosterUrl = logo
        ch.SDPosterUrl = logo
    end if
end sub

function NxCopyChannel(src as Object) as Object
    n = CreateObject("roSGNode", "ContentNode")
    n.title = src.title
    n.url = src.url
    n.streamFormat = src.streamFormat
    n.HDPosterUrl = src.HDPosterUrl
    n.SDPosterUrl = src.SDPosterUrl
    n.Live = true
    n.addFields({ nxFav: true })
    n.addField("nxSrc", "node", false)
    n.nxSrc = src
    return n
end function

' ---------------- Favoritos ----------------
function NxLoadFavs() as Object
    favs = CreateObject("roAssociativeArray")
    favs.SetModeCaseSensitive()
    raw = NxRegRead("favs")
    if raw = "" then return favs
    arr = ParseJson(raw)
    if type(arr) = "roArray"
        for each u in arr
            if NxStr(u) <> "" then favs[NxStr(u)] = true
        end for
    end if
    return favs
end function

sub NxSaveFavs(favs as Object)
    arr = []
    for each k in favs
        arr.Push(k)
    end for
    NxRegWrite("favs", FormatJson(arr))
end sub
