package com.smartboxconnect.checker

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** Estado de la revisión (lo que muestra la pantalla). */
data class Estado(
    val fase: Fase = Fase.INICIO,
    val mensaje: String = "",
    val total: Int = 0,
    val revisados: Int = 0,
    val funcionan: Int = 0,
    val fallan: Int = 0,
    val inicioMs: Long = 0,
    val version: Long = 0,
) {
    enum class Fase { INICIO, CARGANDO, LISTA, REVISANDO, PAUSADO, TERMINADO }
}

/**
 * Motor de la revisión. Vive fuera de la pantalla (lo usa el servicio en primer plano), así la revisión
 * sigue aunque la app pase a segundo plano o se apague la pantalla.
 */
object Motor {

    private val viewModelScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val cliente = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _estado = MutableStateFlow(Estado())
    val estado: StateFlow<Estado> = _estado

    var canales: List<Canal> = emptyList(); private set
    /** Grupos de la lista con su cantidad de canales, en el orden de la lista. */
    var grupos: List<Pair<String, Int>> = emptyList(); private set
    val seleccion = LinkedHashSet<String>()
    val resultados = ConcurrentHashMap<String, Probador.Resultado>()

    var simultaneos = 2
    var segundos = 10L

    private var trabajo: Job? = null
    @Volatile private var pausado = false

    /** Actualización atómica: varias pruebas terminan a la vez en distintos hilos. */
    private fun publicar(f: (Estado) -> Estado) {
        _estado.update { actual -> f(actual).let { it.copy(version = actual.version + 1) } }
    }

    val revisando: Boolean
        get() = _estado.value.fase == Estado.Fase.REVISANDO || _estado.value.fase == Estado.Fase.PAUSADO

    fun cargar(url: String) {
        if (url.isBlank()) return
        cargarDesde("Cargando lista…") { Listas.descargar(cliente, url.trim()) }
    }

    /** Lista guardada en el equipo (archivo .m3u / .m3u8): [leer] devuelve su texto. */
    fun cargarArchivo(nombre: String, leer: () -> String) {
        cargarDesde("Leyendo $nombre…") {
            val lista = Listas.m3u(leer())
            if (lista.isEmpty()) throw IllegalStateException("el archivo no es una lista M3U con canales")
            lista
        }
    }

    private fun cargarDesde(aviso: String, obtener: () -> List<Canal>) {
        detener()
        publicar { Estado(fase = Estado.Fase.CARGANDO, mensaje = aviso) }
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { obtener() } }
            r.onSuccess { lista ->
                canales = lista
                grupos = lista.groupingBy { it.grupo }.eachCount().toList()
                seleccion.clear()
                resultados.clear()
                publicar {
                    Estado(fase = Estado.Fase.LISTA, mensaje = "${lista.size} canales en ${grupos.size} grupos. Elige qué grupos revisar.")
                }
            }.onFailure { e ->
                publicar { Estado(fase = Estado.Fase.INICIO, mensaje = "No se pudo cargar: ${e.message ?: "error de conexión"}") }
            }
        }
    }

    fun elegidos(): List<Canal> = canales.filter { it.grupo in seleccion }

    fun iniciar() {
        val lista = elegidos()
        if (lista.isEmpty()) {
            publicar { it.copy(mensaje = "Marca al menos un grupo para revisar.") }
            return
        }
        trabajo?.cancel()
        pausado = false
        resultados.keys.retainAll(lista.map { it.url }.toSet())
        val pendientes = lista.filter { !resultados.containsKey(it.url) }
        publicar {
            it.copy(
                fase = Estado.Fase.REVISANDO, mensaje = "", total = lista.size, revisados = resultados.size,
                funcionan = resultados.values.count { r -> r == Probador.Resultado.FUNCIONA },
                fallan = resultados.values.count { r -> r == Probador.Resultado.FALLA },
                inicioMs = System.currentTimeMillis(),
            )
        }
        val semaforo = Semaphore(simultaneos)
        trabajo = viewModelScope.launch(Dispatchers.IO) {
            val tareas = pendientes.map { c ->
                launch {
                    semaforo.withPermit {
                        while (pausado) delay(300)
                        val r = Probador.probar(cliente, c.url, segundos)
                        resultados[c.url] = r
                        publicar {
                            it.copy(
                                revisados = it.revisados + 1,
                                funcionan = it.funcionan + if (r == Probador.Resultado.FUNCIONA) 1 else 0,
                                fallan = it.fallan + if (r == Probador.Resultado.FALLA) 1 else 0,
                            )
                        }
                    }
                }
            }
            tareas.forEach { it.join() }
            publicar { it.copy(fase = Estado.Fase.TERMINADO, mensaje = "Revisión terminada.") }
        }
    }

    fun pausar() {
        pausado = true
        publicar { it.copy(fase = Estado.Fase.PAUSADO) }
    }

    fun continuar() {
        pausado = false
        publicar { it.copy(fase = Estado.Fase.REVISANDO) }
    }

    fun detener() {
        trabajo?.cancel()
        trabajo = null
        pausado = false
        if (_estado.value.fase == Estado.Fase.REVISANDO || _estado.value.fase == Estado.Fase.PAUSADO) {
            publicar { it.copy(fase = Estado.Fase.TERMINADO, mensaje = "Revisión detenida. Puedes continuar con «Revisar»: lo ya probado no se repite.") }
        }
    }

    fun funcionan(): List<Canal> = elegidos().filter { resultados[it.url] == Probador.Resultado.FUNCIONA }
    fun fallan(): List<Canal> = elegidos().filter { resultados[it.url] == Probador.Resultado.FALLA }
}
