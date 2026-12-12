package com.smartboxconnect.sbctv

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class CanalesAdapter(
    private val alElegir: (posicion: Int) -> Unit,
    private val alEnfocar: (posicion: Int) -> Unit,
    private val alMantener: (posicion: Int) -> Unit,
    private val esFavorito: (Canal) -> Boolean,
    /** En gama baja no se anima el foco ni se hace fundido de logos. */
    private val animar: Boolean,
) : RecyclerView.Adapter<CanalesAdapter.VH>() {

    /** Modo Voz (baja visión): número y nombre más grandes. */
    var grande = false
        set(v) { if (field != v) { field = v; notifyDataSetChanged() } }

    var canales: List<Canal> = emptyList()
        set(v) { field = v; notifyDataSetChanged() }

    var sonando: Canal? = null
        set(v) {
            val antes = field?.let { canales.indexOf(it) } ?: -1
            field = v
            if (antes >= 0) notifyItemChanged(antes)
            val ahora = v?.let { canales.indexOf(it) } ?: -1
            if (ahora >= 0) notifyItemChanged(ahora)
        }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val num: TextView = v.findViewById(R.id.num)
        val iniciales: TextView = v.findViewById(R.id.iniciales)
        val logo: ImageView = v.findViewById(R.id.logo)
        val nombre: TextView = v.findViewById(R.id.nombre)
        val estrella: TextView = v.findViewById(R.id.estrella)
        val categoria: TextView = v.findViewById(R.id.categoria)
    }

    fun refrescar(c: Canal) {
        val i = canales.indexOf(c)
        if (i >= 0) notifyItemChanged(i)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val vh = VH(LayoutInflater.from(parent.context).inflate(R.layout.item_canal, parent, false))
        vh.itemView.setOnClickListener { vh.bindingAdapterPosition.takeIf { it >= 0 }?.let(alElegir) }
        vh.itemView.setOnLongClickListener {
            vh.bindingAdapterPosition.takeIf { it >= 0 }?.let(alMantener)
            true
        }
        vh.itemView.setOnFocusChangeListener { v, foco ->
            if (foco) vh.bindingAdapterPosition.takeIf { it >= 0 }?.let(alEnfocar)
            if (animar) {
                val escala = if (foco) 1.03f else 1f
                v.animate().scaleX(escala).scaleY(escala).setDuration(120).start()
            }
        }
        return vh
    }

    override fun getItemCount() = canales.size

    override fun onBindViewHolder(h: VH, pos: Int) {
        val c = canales[pos]
        h.num.text = c.numero.toString()
        h.nombre.text = c.nombre
        h.nombre.isSelected = c == sonando
        h.categoria.text = if (c.esYoutube()) listOf(c.categoria, "YouTube").filter { it.isNotBlank() }.joinToString(" · ") else c.categoria
        h.categoria.visibility = if (h.categoria.text.isNullOrBlank()) View.GONE else View.VISIBLE
        h.estrella.visibility = if (esFavorito(c)) View.VISIBLE else View.GONE
        h.nombre.textSize = if (grande) 22f else 16f
        h.num.textSize = if (grande) 20f else 15f
        h.categoria.textSize = if (grande) 15f else 12f
        Logos.cargar(h.logo, h.logo.parent as View, h.iniciales, c, 176, 112)
        // Lo que leen el Modo Voz y TalkBack: «Canal 7, TVN, Noticias, favorito, sonando ahora».
        val ctx = h.itemView.context
        h.itemView.contentDescription = listOfNotNull(
            ctx.getString(R.string.voz_item, c.numero, c.nombre),
            h.categoria.text?.toString()?.takeIf { it.isNotBlank() },
            if (esFavorito(c)) ctx.getString(R.string.voz_favorito) else null,
            if (c == sonando) ctx.getString(R.string.voz_sonando) else null,
        ).joinToString(", ")
    }
}

class CategoriasAdapter(private val alElegir: (posicion: Int) -> Unit) :
    RecyclerView.Adapter<CategoriasAdapter.VH>() {

    var categorias: List<String> = emptyList()
        set(v) { field = v; notifyDataSetChanged() }

    /** Chip activo; -1 si ninguno (por ejemplo, viendo favoritos). */
    var activa = 0
        set(v) {
            val antes = field
            field = v
            if (antes in categorias.indices) notifyItemChanged(antes)
            if (v in categorias.indices) notifyItemChanged(v)
        }

    class VH(val texto: TextView) : RecyclerView.ViewHolder(texto)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val vh = VH(LayoutInflater.from(parent.context).inflate(R.layout.item_categoria, parent, false) as TextView)
        vh.texto.setOnClickListener { vh.bindingAdapterPosition.takeIf { it >= 0 }?.let(alElegir) }
        return vh
    }

    override fun getItemCount() = categorias.size

    override fun onBindViewHolder(h: VH, pos: Int) {
        h.texto.text = categorias[pos]
        h.texto.isActivated = pos == activa
    }
}

/** Mosaico del panel «Categorías»: ícono con los colores de la categoría, nombre y cantidad de canales. */
class TilesAdapter(private val alElegir: (Categorias.Cat) -> Unit) : RecyclerView.Adapter<TilesAdapter.VH>() {

    var items: List<Pair<Categorias.Cat, Int?>> = emptyList()
        set(v) { field = v; notifyDataSetChanged() }
    var activa: String? = null

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val icono: ImageView = v.findViewById(R.id.tileIcono)
        val nombre: TextView = v.findViewById(R.id.tileNombre)
        val cuenta: TextView = v.findViewById(R.id.tileCuenta)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val vh = VH(LayoutInflater.from(parent.context).inflate(R.layout.item_tile_categoria, parent, false))
        vh.itemView.setOnClickListener { items.getOrNull(vh.bindingAdapterPosition)?.let { alElegir(it.first) } }
        return vh
    }

    override fun getItemCount() = items.size

    override fun onBindViewHolder(h: VH, pos: Int) {
        val (cat, n) = items[pos]
        h.icono.setImageResource(cat.icono)
        h.icono.background = android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TL_BR, intArrayOf(cat.color1, cat.color2),
        ).apply { shape = android.graphics.drawable.GradientDrawable.OVAL }
        h.nombre.text = cat.nombre
        val ctx = h.itemView.context
        h.cuenta.text = when (n) {
            null -> ctx.getString(R.string.eventos_contenido)
            1 -> ctx.getString(R.string.un_canal)
            else -> ctx.getString(R.string.n_canales, n)
        }
        h.itemView.isActivated = cat.nombre == activa
        h.itemView.contentDescription = "${cat.nombre}, ${h.cuenta.text}"
    }
}
