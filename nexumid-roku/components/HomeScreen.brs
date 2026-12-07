' Grilla de categorias y canales con favoritos
sub init()
    m.cats = m.top.findNode("cats")
    m.chans = m.top.findNode("chans")
    m.catTitle = m.top.findNode("catTitle")
    m.licInfo = m.top.findNode("licInfo")
    m.licInfo2 = m.top.findNode("licInfo2")
    m.empty = m.top.findNode("empty")

    m.focusArea = "cats"
    m.cats.observeField("itemFocused", "onCatFocused")
    m.cats.observeField("itemSelected", "onCatSelected")
    m.chans.observeField("itemSelected", "onChanSelected")
    m.top.observeField("focusedChild", "onFocusChanged")
end sub

sub onFocusChanged()
    if m.top.hasFocus()
        if m.focusArea = "chans" and channelCount() > 0
            m.chans.setFocus(true)
        else
            m.focusArea = "cats"
            m.cats.setFocus(true)
        end if
    end if
end sub

sub onInfo()
    i = m.top.info
    if i = invalid then return
    line1 = ""
    if NxStr(i.client) <> "" then line1 = NxStr(i.client) + "    "
    if NxStr(i.expires) <> ""
        line1 = line1 + "Vence: " + NxStr(i.expires)
    else
        line1 = line1 + "Sin vencimiento"
    end if
    m.licInfo.text = line1
    line2 = "Equipo " + NxStr(i.code) + "    Lista: " + NxStr(i.listName)
    if i.listCount > 1 then line2 = line2 + " (" + NxStr(i.listPos) + "/" + NxStr(i.listCount) + ", * en categorias para cambiar)"
    if NxStr(i.message) <> "" then line2 = NxStr(i.message) + "    " + line2
    m.licInfo2.text = line2
end sub

sub onContent()
    root = m.top.content
    if root = invalid then return
    m.cats.content = root
    start = 0
    if root.getChildCount() > 1 and root.getChild(0).getChildCount() = 0 then start = 1
    m.focusArea = "cats"
    m.cats.jumpToItem = start
    showCategory(start)
end sub

sub onCatFocused()
    showCategory(m.cats.itemFocused)
end sub

sub showCategory(idx as Integer)
    root = m.top.content
    if root = invalid or idx < 0 or idx >= root.getChildCount() then return
    cat = root.getChild(idx)
    m.currentCat = idx
    m.chans.content = cat
    n = cat.getChildCount()
    m.catTitle.text = UCase(cat.title) + "  (" + n.ToStr() + ")"
    if n = 0
        m.empty.visible = true
        if idx = 0
            m.empty.text = "Aun no tienes favoritos." + Chr(10) + "Marca un canal con el boton * para agregarlo."
        else
            m.empty.text = "Esta categoria no tiene canales."
        end if
    else
        m.empty.visible = false
    end if
end sub

sub onCatSelected()
    if channelCount() > 0
        m.focusArea = "chans"
        m.chans.setFocus(true)
    end if
end sub

sub onChanSelected()
    idx = m.chans.itemSelected
    m.top.playRequest = { list: m.chans.content, index: idx }
end sub

sub onJumpTo()
    i = m.top.jumpTo
    if i >= 0 and i < channelCount()
        m.chans.jumpToItem = i
    end if
end sub

function channelCount() as Integer
    c = m.chans.content
    if c = invalid then return 0
    return c.getChildCount()
end function

' ---------------- Favoritos ----------------
sub toggleFavorite()
    root = m.top.content
    cat = m.chans.content
    if root = invalid or cat = invalid then return
    idx = m.chans.itemFocused
    ch = cat.getChild(idx)
    if ch = invalid then return

    favCat = root.getChild(0)
    favs = NxLoadFavs()
    u = ch.url

    if favs.DoesExist(u)
        favs.Delete(u)
        ' Quita la copia en Favoritos y desmarca el original
        for i = favCat.getChildCount() - 1 to 0 step -1
            f = favCat.getChild(i)
            if f.url = u
                src = f.nxSrc
                if src <> invalid then src.nxFav = false
                favCat.removeChildIndex(i)
            end if
        end for
        if ch.hasField("nxFav") then ch.nxFav = false
    else
        favs[u] = true
        if not ch.hasField("nxFav") then ch.addFields({ nxFav: false })
        ch.nxFav = true
        favCat.appendChild(NxCopyChannel(ch))
    end if
    NxSaveFavs(favs)

    ' Actualiza contador y foco si estamos en Favoritos
    showCategory(m.currentCat)
    n = channelCount()
    if n = 0
        m.focusArea = "cats"
        m.cats.setFocus(true)
    else if m.chans.itemFocused >= n
        m.chans.jumpToItem = n - 1
    end if
end sub

' ---------------- Teclas ----------------
function onKeyEvent(key as String, press as Boolean) as Boolean
    if not press then return false

    if m.chans.hasFocus()
        if key = "left" or key = "back"
            m.focusArea = "cats"
            m.cats.setFocus(true)
            return true
        else if key = "options"
            toggleFavorite()
            return true
        end if
    else if m.cats.hasFocus()
        if key = "right" and channelCount() > 0
            m.focusArea = "chans"
            m.chans.setFocus(true)
            return true
        else if key = "options"
            m.top.switchList = true
            return true
        end if
    end if
    return false
end function
