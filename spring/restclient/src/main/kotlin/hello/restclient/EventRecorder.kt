package hello.restclient

import java.util.concurrent.CopyOnWriteArrayList

class EventRecorder {
    private val events = CopyOnWriteArrayList<String>()

    fun record(event: String) {
        events.add(event)
    }

    fun snapshot(): List<String> = events.toList()

    fun clear() {
        events.clear()
    }

    fun chainEvents(): List<String> =
        events.filter { it.startsWith("BEFORE:") || it.startsWith("AFTER:") }

    fun errorHandlerEvents(): List<String> =
        events.filter { it.startsWith("errorHandler.") }
}
