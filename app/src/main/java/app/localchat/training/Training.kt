package app.localchat.training

import app.localchat.core.Http
import app.localchat.core.Signal
import app.localchat.core.Upload
import app.localchat.core.objects
import app.localchat.core.text
import app.localchat.core.tr
import java.util.Locale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import org.json.JSONObject

/** What a new training is asked to do. [data] is the file with the examples, as the server named it when it got it. */
data class Lesson(
    val name: String, val model: String, val data: String, val whole: Boolean = false, val rounds: Int = 3,
    val rate: Double = 0.0002, val batch: Int = 2, val method: String = "sft", val engine: String = "",
)

/** Something the server works on for a while: a training, or making a model smaller. [use] tells how putting it to use goes. */
data class Work(val id: String, val name: String, val status: String, val message: String, val since: String, val use: String, val useMessage: String, val model: String) {
    val done get() = status == "completed"
    val failed get() = status == "failed"
    val going get() = !done && !failed && status != "stopped"
    val shown
        get() = when {
            use == "exporting" || use == "importing" -> tr("Being made ready to use")
            use == "failed" -> tr("Couldn't be made ready: {}", useMessage)
            model.isNotEmpty() -> tr("In use as {}", model)
            failed -> tr("Failed: {}", message)
            done -> tr("Ready")
            status == "stopped" -> tr("Stopped")
            status == "queued" -> tr("Waiting its turn")
            else -> message.ifEmpty { tr("Running") }
        }
}

/** How far it is, in percent; a training also tells its round, and [error], which should fall. */
data class Progress(val percent: Float, val round: Float, val rounds: Float, val error: Float, val left: Float, val status: String, val message: String)

/** The model as it was at a step of a training. */
data class Copy(val path: String, val step: Int, val error: Double)

/** Training models and making them smaller. All of it runs on the server. */
object Training {
    private const val TRAININGS = "/api/fine-tuning"
    private const val SHRINKS = "/api/quantization"

    /** The engines that can train or make smaller here; none until one is installed. */
    suspend fun engines(http: Http, shrink: Boolean): List<String> = http.list((if (shrink) SHRINKS else TRAININGS) + "/backends").map { it.text("name") }.filter(String::isNotEmpty)

    suspend fun trainings(http: Http): List<Work> = http.list("$TRAININGS/jobs").map { work(it, "export") }.sortedByDescending(Work::since)

    suspend fun shrinks(http: Http): List<Work> = http.list("$SHRINKS/jobs").map { work(it, "import") }.sortedByDescending(Work::since)

    suspend fun training(http: Http, id: String): Work = work(http.get(job(TRAININGS, id)), "export")

    private fun work(json: JSONObject, use: String) = Work(
        json.text("id"), json.optJSONObject("extra_options")?.text(NAME).orEmpty().ifEmpty { json.text("model").substringAfterLast('/') + json.text("quantization_type").let { if (it.isEmpty()) "" else " · " + size(it) } },
        json.text("status"), json.text("message"), json.text("created_at"), json.text("${use}_status"), json.text("${use}_message"), if (json.text("${use}_status") == "completed") json.text("${use}_model_name") else "",
    )

    private fun size(type: String) = type.substringBefore('_').uppercase(Locale.ROOT)

    /** Sends a file with examples; what it is called on the server is what a [Lesson] takes. */
    suspend fun send(http: Http, file: Upload): String = http.form("$TRAININGS/datasets", "file", listOf(file)).getString("path")

    suspend fun start(http: Http, lesson: Lesson) = http.post("$TRAININGS/jobs", body(lesson))

    fun body(lesson: Lesson): JSONObject = JSONObject()
        .put("model", lesson.model).put("backend", lesson.engine).put("dataset_source", lesson.data)
        .put("training_type", if (lesson.whole) "full" else "lora").put("training_method", lesson.method)
        .put("num_epochs", lesson.rounds).put("learning_rate", lesson.rate).put("batch_size", lesson.batch)
        .put("extra_options", JSONObject().put(NAME, lesson.name))

    /** How the training [id] goes, for as long as it does. */
    fun follow(http: Http, id: String): Flow<Progress> = follow(http, TRAININGS, id)

    private fun follow(http: Http, kind: String, id: String) = http.events(job(kind, id) + "/progress").filterIsInstance<Signal.Event>().map { progress(JSONObject(it.data)) }

    fun progress(json: JSONObject) = Progress(
        json.optDouble("progress_percent", 0.0).toFloat(), json.optDouble("current_epoch", 0.0).toFloat(), json.optDouble("total_epochs", 0.0).toFloat(),
        json.optDouble("loss", 0.0).toFloat(), json.optDouble("eta_seconds", 0.0).toFloat(), json.text("status"), json.text("message"),
    )

    /** Ends a training, and keeps the model as it is then. */
    suspend fun stop(http: Http, id: String) = http.post(job(TRAININGS, id) + "/stop?save_checkpoint=true")

    suspend fun copies(http: Http, id: String): List<Copy> = http.get(job(TRAININGS, id) + "/checkpoints").objects("checkpoints").map { Copy(it.text("path"), it.optInt("step"), it.optDouble("loss", 0.0)) }.sortedByDescending(Copy::step)

    /** Makes [copy] a model of the server named [name]: a small addition to its base, or a whole one. */
    suspend fun use(http: Http, id: String, copy: Copy, name: String, whole: Boolean) =
        http.post(job(TRAININGS, id) + "/export", JSONObject().put("name", name).put("checkpoint_path", copy.path).put("export_format", if (whole) "gguf" else "lora").apply { if (whole) put("quantization_method", "q4_k_m") })

    suspend fun remove(http: Http, id: String) = http.delete(job(TRAININGS, id))

    /** Makes [model] smaller, as [type] (such as "q4_k_m"). */
    suspend fun shrink(http: Http, model: String, type: String, engine: String) = http.post("$SHRINKS/jobs", JSONObject().put("model", model).put("backend", engine).put("quantization_type", type))

    suspend fun stopShrink(http: Http, id: String) = http.post(job(SHRINKS, id) + "/stop")

    suspend fun useShrunk(http: Http, id: String, name: String) = http.post(job(SHRINKS, id) + "/import", JSONObject().put("name", name))

    suspend fun removeShrunk(http: Http, id: String) = http.delete(job(SHRINKS, id))

    private fun job(kind: String, id: String) = Http.path("$kind/jobs", id)

    /** Where the app keeps the name of a training: the server has no field for one, and engines pass over options they don't know. */
    private const val NAME = "title"
}
