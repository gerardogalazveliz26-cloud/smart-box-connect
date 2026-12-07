' Flujo general (equivalente a Splash + ActivationActivity + ActivationGuard de Android)
sub init()
    m.cfg = NxConfig()
    m.top.backgroundColor = "0x05070DFF"
    m.top.backgroundUri = ""

    m.loading = m.top.findNode("loading")
    m.loadingLabel = m.top.findNode("loadingLabel")
    m.loadingHint = m.top.findNode("loadingHint")
    m.activation = m.top.findNode("activation")
    m.home = m.top.findNode("home")
    m.player = m.top.findNode("player")

    m.home.observeField("playRequest", "onPlayRequest")
    m.home.observeField("switchList", "onSwitchList")
    m.player.observeField("closed", "onPlayerClosed")

    m.state = ""
    m.busy = false
    m.mode = ""
    m.config = invalid
    m.pendingReload = false
    m.pollStarted = 0

    m.code = NxDeviceCode()
    m.activation.code = NxDisplayCode(m.code)

    ' Espera de activacion (15 s los primeros 10 minutos, luego 60 s)
    m.pollTimer = CreateObject("roSGNode", "Timer")
    m.pollTimer.repeat = false
    m.pollTimer.observeField("fire", "onPollTimer")
    m.top.appendChild(m.pollTimer)

    ' Vigilancia con la app en uso: baja, vencimiento o cambio de lista (cada 3 minutos)
    m.guardTimer = CreateObject("roSGNode", "Timer")
    m.guardTimer.repeat = true
    m.guardTimer.duration = m.cfg.guardSec
    m.guardTimer.observeField("fire", "onGuardTimer")
    m.top.appendChild(m.guardTimer)

    m.payload = loadPayload()
    m.listIndex = NxDigitsToInt(NxRegRead("listidx"))

    if m.payload <> invalid and m.payload.lists.Count() > 0
        if NxIsExpired(m.payload.expiresSec)
            revoke("Tu servicio vencio. Escribenos para renovarlo.")
        else
            startPlaylist()
            m.guardTimer.control = "start"
            runCheck("guard")
        end if
    else
        showActivation("Esperando la activacion...", false)
    end if
end sub

' ---------------- Datos guardados ----------------
function loadPayload() as Dynamic
    p = ParseJson(NxRegRead("payload"))
    if type(p) <> "roAssociativeArray" then return invalid
    if type(p.lists) <> "roArray" then return invalid
    if NxIsNull(p.expiresSec) then p.expiresSec = 0
    return p
end function

sub savePayload(p as Object)
    m.payload = p
    NxRegWrite("payload", FormatJson(p))
end sub

function currentList() as Dynamic
    if m.payload = invalid then return invalid
    n = m.payload.lists.Count()
    if n = 0 then return invalid
    if m.listIndex < 0 or m.listIndex >= n then m.listIndex = 0
    return m.payload.lists[m.listIndex]
end function

' ---------------- Pantallas ----------------
sub hideAll()
    m.loading.visible = false
    m.activation.visible = false
    m.home.visible = false
    m.player.visible = false
end sub

sub showLoading(text as String, hint as String)
    hideAll()
    m.state = "loading"
    m.loadingLabel.text = text
    m.loadingHint.text = hint
    m.loading.visible = true
    m.top.setFocus(true)
end sub

sub showError(text as String)
    hint = "OK: reintentar      Atras: salir"
    if m.payload <> invalid and m.payload.lists.Count() > 1 then hint = "OK: reintentar      *: usar otra lista      Atras: salir"
    showLoading(text, hint)
    m.state = "error"
end sub

sub showActivation(status as String, isError as Boolean)
    hideAll()
    m.state = "activation"
    m.guardTimer.control = "stop"
    m.activation.statusError = isError
    m.activation.status = status
    m.activation.visible = true
    m.activation.setFocus(true)
    m.pollStarted = NxNowSec()
    runCheck("poll")
end sub

sub showHome()
    hideAll()
    m.state = "home"
    m.home.visible = true
    m.home.setFocus(true)
end sub

' ---------------- Consulta de activacion ----------------
sub runCheck(mode as String)
    if m.busy
        if mode = "poll" then schedulePoll(5)
        return
    end if
    m.busy = true
    m.mode = mode
    m.task = CreateObject("roSGNode", "ActivationTask")
    m.task.withConfig = (m.config = invalid)
    m.task.observeField("result", "onCheckResult")
    if mode = "poll" then m.task.observeField("progress", "onProgress")
    m.task.control = "RUN"
end sub

sub onProgress()
    if m.state = "activation"
        m.activation.statusError = false
        m.activation.status = m.task.progress
    end if
end sub

sub schedulePoll(sec as Integer)
    if m.state <> "activation" then return
    m.pollTimer.control = "stop"
    m.pollTimer.duration = sec
    m.pollTimer.control = "start"
end sub

sub onPollTimer()
    if m.state = "activation" then runCheck("poll")
end sub

sub onGuardTimer()
    if m.payload <> invalid then runCheck("guard")
end sub

function pollInterval() as Integer
    if NxNowSec() - m.pollStarted < 600 then return m.cfg.pollFastSec
    return m.cfg.pollSlowSec
end function

sub onCheckResult()
    r = m.task.result
    m.busy = false
    if r = invalid then return
    if type(r.config) = "roAssociativeArray"
        m.config = r.config
        m.activation.config = r.config
    end if

    if m.mode = "poll"
        handlePoll(r)
    else
        handleGuard(r)
    end if
end sub

sub handlePoll(r as Object)
    if m.state <> "activation" then return
    if r.status = "found"
        p = r.payload
        if NxIsExpired(p.expiresSec)
            m.activation.statusError = true
            m.activation.status = "Tu servicio vencio. Escribenos para renovarlo."
            schedulePoll(30)
        else if p.lists.Count() = 0
            m.activation.statusError = true
            m.activation.status = "La activacion no tiene una lista valida. Avisale a tu proveedor."
            schedulePoll(pollInterval())
        else
            savePayload(p)
            m.listIndex = 0
            NxRegWrite("listidx", "0")
            m.activation.statusError = false
            m.activation.status = "Equipo activado! Cargando tus canales..."
            m.guardTimer.control = "start"
            startPlaylist()
        end if
    else if r.status = "notfound"
        m.activation.statusError = false
        m.activation.status = "Esperando la activacion..."
        schedulePoll(pollInterval())
    else
        m.activation.statusError = true
        m.activation.status = "Sin conexion, reintentando..."
        schedulePoll(pollInterval())
    end if
end sub

sub handleGuard(r as Object)
    if m.payload = invalid then return
    if r.status = "notfound"
        revoke("Este equipo fue desactivado por tu proveedor.")
    else if r.status = "found"
        p = r.payload
        if NxIsExpired(p.expiresSec)
            revoke("Tu servicio vencio. Escribenos para renovarlo.")
        else if NxStr(p.updated) <> NxStr(m.payload.updated) and p.lists.Count() > 0
            before = currentList()
            savePayload(p)
            after = currentList()
            changed = true
            if before <> invalid
                changed = before.server <> after.server or before.user <> after.user or before.pass <> after.pass
            end if
            if changed
                if m.state = "player"
                    m.pendingReload = true
                else
                    startPlaylist()
                end if
            else
                updateHomeInfo()
            end if
        end if
    else
        ' Sin conexion: se respeta la fecha de vencimiento guardada
        if NxIsExpired(m.payload.expiresSec) then revoke("Tu servicio vencio. Escribenos para renovarlo.")
    end if
end sub

' El proveedor dio de baja el equipo o vencio: se quitan las listas y se muestra el codigo
sub revoke(message as String)
    m.guardTimer.control = "stop"
    m.player.stopRequest = true
    m.payload = invalid
    NxRegDelete("payload")
    NxRegDelete("lastbody")
    showActivation(message, true)
end sub

' ---------------- Canales ----------------
sub startPlaylist()
    l = currentList()
    if l = invalid
        revoke("La activacion no tiene una lista valida. Avisale a tu proveedor.")
        return
    end if
    m.pendingReload = false
    showLoading("Cargando canales...", l.name)
    m.plTask = CreateObject("roSGNode", "PlaylistTask")
    m.plTask.list = l
    m.plTask.observeField("result", "onPlaylist")
    m.plTask.control = "RUN"
end sub

sub onPlaylist()
    r = m.plTask.result
    if r.ok = true
        updateHomeInfo()
        m.home.content = m.plTask.content
        showHome()
    else
        showError(r.message)
    end if
end sub

sub updateHomeInfo()
    l = currentList()
    if l = invalid then return
    m.home.info = {
        client: NxStr(m.payload.client)
        message: NxStr(m.payload.message)
        expires: NxFormatDate(m.payload.expiresSec)
        listName: l.name
        listPos: m.listIndex + 1
        listCount: m.payload.lists.Count()
        code: NxDisplayCode(m.code)
    }
end sub

sub onSwitchList()
    if m.payload = invalid or m.payload.lists.Count() < 2 then return
    m.listIndex = (m.listIndex + 1) mod m.payload.lists.Count()
    NxRegWrite("listidx", m.listIndex.ToStr())
    startPlaylist()
end sub

' ---------------- Reproductor ----------------
sub onPlayRequest()
    req = m.home.playRequest
    if req = invalid then return
    m.home.visible = false
    m.player.visible = true
    m.state = "player"
    m.player.request = req
    m.player.setFocus(true)
end sub

sub onPlayerClosed()
    if m.payload = invalid then return
    if m.pendingReload
        startPlaylist()
        return
    end if
    m.home.jumpTo = m.player.currentIndex
    showHome()
end sub

' ---------------- Teclas ----------------
function onKeyEvent(key as String, press as Boolean) as Boolean
    if not press then return false
    if m.state = "error"
        if key = "OK"
            startPlaylist()
            return true
        else if key = "options"
            onSwitchList()
            return true
        end if
    end if
    return false
end function
