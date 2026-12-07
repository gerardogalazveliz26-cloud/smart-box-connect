' Muestra el codigo NX del equipo mientras se espera la activacion del panel
sub init()
    m.codeLabel = m.top.findNode("codeLabel")
    m.status = m.top.findNode("status")
    m.contact = m.top.findNode("contact")
    m.trialTitle = m.top.findNode("trialTitle")
    m.whatsapp = m.top.findNode("whatsapp")
end sub

sub onCode()
    m.codeLabel.text = m.top.code
end sub

sub onStatus()
    m.status.text = m.top.status
    if m.top.statusError
        m.status.color = "0xFF5A78FF"
    else
        m.status.color = "0x00B4FFFF"
    end if
end sub

sub onConfig()
    c = m.top.config
    if c = invalid then return
    w = NxStr(c.whatsapp)
    digits = ""
    for i = 1 to Len(w)
        ch = Mid(w, i, 1)
        if ch >= "0" and ch <= "9" then digits = digits + ch
    end for
    if Len(digits) < 8 then return
    shown = "+" + digits
    if Left(digits, 3) = "569" and Len(digits) = 11
        shown = "+56 9 " + Mid(digits, 4, 4) + " " + Mid(digits, 8)
    end if
    title = NxStr(c.trialTitle)
    if title = "" then title = "Necesitas ayuda o una prueba?"
    m.trialTitle.text = title
    m.whatsapp.text = "WhatsApp: " + shown
    m.contact.visible = true
end sub
