package app.localchat.training

import app.localchat.core.FakeServer
import app.localchat.core.say
import app.localchat.core.write
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

class TrainingTest {
    @get:Rule val server = FakeServer()

    @Test fun aLessonIsSentAsTheServerTakesIt() {
        val body = Training.body(Lesson("Garden helper", "Qwen/Qwen3-1.7B", "/data/a.jsonl", engine = "trl"))
        assertEquals(listOf("lora", "sft", "trl", "/data/a.jsonl"), listOf("training_type", "training_method", "backend", "dataset_source").map(body::getString))
        assertEquals(3, body.getInt("num_epochs"))
        assertEquals("Garden helper", body.getJSONObject("extra_options").getString("title"))
    }

    @Test fun workSaysHowItIs() = runBlocking {
        server.on("/api/fine-tuning/jobs", """[{"id":"1","model":"a/b","status":"training","created_at":"2026-12-01"},{"id":"2","model":"a/b","status":"completed","created_at":"2026-12-02","extra_options":{"title":"Helper"},"export_status":"completed","export_model_name":"helper"},
            {"id":"3","model":"a/c","status":"failed","message":"out of memory","created_at":"2026-12-03"}]""")
        val works = Training.trainings(server.http)
        assertEquals(listOf("c", "Helper", "b"), works.map(Work::name))
        assertEquals(listOf("Failed: out of memory", "In use as helper", "Running"), works.map(Work::shown))
        assertEquals(listOf(false, false, true), works.map(Work::going))
    }

    @Test fun progressEndsWithTheTraining() = runBlocking {
        server.on("/api/fine-tuning/jobs/1/progress") {
            it.say("data: {\"progress_percent\":64,\"current_epoch\":1.9,\"total_epochs\":3,\"loss\":0.9,\"status\":\"training\"}\n\n")
            it.write("data: {\"progress_percent\":100,\"status\":\"completed\"}\n\n")
        }
        val all = Training.follow(server.http, "1").toList()
        assertEquals(listOf(64f, 100f), all.map(Progress::percent))
        assertFalse(all.first().status == "completed")
    }
}
