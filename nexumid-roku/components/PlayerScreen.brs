' Reproductor en vivo con zapping y reintento automatico
sub init()
    m.video = m.top.findNode("video")
    m.osd = m.top.findNode("osd")
    m.osdLogo = m.top.findNode("osdLogo")
    m.osdNum = m.top.findNode("osdNum")
    m.osdTitle = m.top.findNode("osdTitle")
    m.error = m.top.findNode("error")
    m.osdTimer = m.top.findNode("osdTimer")
    m.zapTimer = m.top.findNode("zapTimer")

    m.video.observeField("state", "onState")
    m.osdTimer.observeField("fire", "hideOsd")
    m.zapTimer.observeField("fire", "playCurrent")

    m.list = invalid
    m.index = 0
    m.retries = 0
end sub

sub onRequest()
    r = m.top.request
    if r = invalid or r.list = invalid then return
    m.list = r.list
    m.index = r.index
    m.retries = 0
    playCurrent()
end sub

sub onStopRequest()
    m.video.control = "stop"
    m.video.content = invalid
end sub

function count() as Integer
    if m.list = invalid then return 0
    return m.list.getChildCount()
end function

sub playCurrent()
    if count() = 0 then return
    ch = m.list.getChild(m.index)
    if ch = invalid then return
    m.top.currentIndex = m.index

    c = CreateObject("roSGNode", "ContentNode")
    c.url = ch.url
    c.title = ch.title
    c.streamFormat = ch.streamFormat
    c.Live = true

    m.error.visible = false
    m.video.control = "stop"
    m.video.content = c
    m.video.control = "play"
    showOsd(ch)
end sub

sub showOsd(ch as Object)
    m.osdNum.text = "CANAL " + (m.index + 1).ToStr() + " DE " + count().ToStr()
    m.osdTitle.text = ch.title
    m.osdLogo.uri = ch.HDPosterUrl
    m.osd.visible = true
    m.osdTimer.control = "stop"
    m.osdTimer.control = "start"
end sub

sub hideOsd()
    m.osd.visible = false
end sub

sub onState()
    state = m.video.state
    if state = "playing"
        m.retries = 0
        m.error.visible = false
    else if state = "error"
        if m.retries < 2
            m.retries = m.retries + 1
            m.error.text = "Reconectando... (" + m.retries.ToStr() + ")"
            m.error.visible = true
            m.zapTimer.control = "start"
        else
            msg = NxStr(m.video.errorMsg)
            m.error.text = "No se pudo reproducir este canal." + Chr(10) + msg + Chr(10) + "OK: reintentar   Arriba/Abajo: otro canal"
            m.error.visible = true
        end if
    end if
end sub

' Cambia de canal; espera un instante para permitir pulsar varias veces seguidas
sub zap(delta as Integer)
    n = count()
    if n = 0 then return
    m.index = m.index + delta
    if m.index >= n then m.index = 0
    if m.index < 0 then m.index = n - 1
    m.retries = 0
    m.top.currentIndex = m.index
    ch = m.list.getChild(m.index)
    if ch <> invalid then showOsd(ch)
    m.zapTimer.control = "stop"
    m.zapTimer.control = "start"
end sub

function onKeyEvent(key as String, press as Boolean) as Boolean
    if not press then return false
    if key = "back"
        m.zapTimer.control = "stop"
        m.osdTimer.control = "stop"
        m.video.control = "stop"
        m.video.content = invalid
        m.osd.visible = false
        m.error.visible = false
        m.top.closed = true
        return true
    else if key = "up" or key = "channelUp"
        zap(1)
        return true
    else if key = "down" or key = "channelDown"
        zap(-1)
        return true
    else if key = "OK"
        if m.error.visible
            m.retries = 0
            playCurrent()
        else if m.osd.visible
            hideOsd()
        else
            ch = m.list.getChild(m.index)
            if ch <> invalid then showOsd(ch)
        end if
        return true
    end if
    return false
end function
