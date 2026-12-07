' Fila de canal: logo, numero, nombre y estrella de favorito
sub init()
    m.bg = m.top.findNode("bg")
    m.accent = m.top.findNode("accent")
    m.num = m.top.findNode("num")
    m.logo = m.top.findNode("logo")
    m.title = m.top.findNode("title")
    m.star = m.top.findNode("star")
    m.node = invalid
end sub

sub onContent()
    if m.node <> invalid then m.node.unobserveField("nxFav")
    c = m.top.itemContent
    m.node = c
    if c = invalid then return
    m.title.text = c.title
    m.logo.uri = c.HDPosterUrl
    if c.hasField("nxFav")
        c.observeField("nxFav", "updateStar")
    end if
    updateStar()
end sub

sub updateStar()
    c = m.node
    if c <> invalid and c.hasField("nxFav") and c.nxFav = true
        m.star.text = "*"
    else
        m.star.text = ""
    end if
end sub

sub onIndex()
    m.num.text = (m.top.index + 1).ToStr()
end sub

sub updateLook()
    focused = m.top.focusPercent > 0.5
    if focused and m.top.listHasFocus
        m.bg.color = "0x00B4FFFF"
        m.title.color = "0x05070DFF"
        m.num.color = "0x05070DFF"
        m.accent.color = "0xFFFFFFFF"
    else if focused
        m.bg.color = "0x16304AFF"
        m.title.color = "0xFFFFFFFF"
        m.num.color = "0x8FA3BFFF"
        m.accent.color = "0x00B4FFFF"
    else
        m.bg.color = "0x0E1626FF"
        m.title.color = "0xE6EEF8FF"
        m.num.color = "0x5C6E88FF"
        m.accent.color = "0x00B4FF00"
    end if
end sub
