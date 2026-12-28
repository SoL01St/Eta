package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.model.catalog.AgentToolCatalog
import io.github.mangi.eta.agent.tool.AgentToolCapabilities
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Test

class AgentToolDefinitionDedupeTest {
    @Test
    fun fromJsonArrayDropsDuplicateToolNamesKeepingFirst() {
        val tools = JSONArray()
            .put(AgentToolDefinition.of("memory_get", "first").toOpenAiToolJson())
            .put(AgentToolDefinition.of("memory_get", "second").toOpenAiToolJson())
            .put(AgentToolDefinition.of("read_file", "read").toOpenAiToolJson())

        val decoded = AgentToolDefinition.fromJsonArray(tools)

        assertEquals(listOf("memory_get", "read_file"), decoded.map { it.name })
        assertEquals("first", decoded.first().description)
    }

    @Test
    fun catalogNeverExposesDuplicateToolNames() {
        val tools = AgentToolCatalog.build(
            terminalTools = true,
            browserTools = true,
            memoryTools = true,
            memoryWritable = true,
            capabilities = AgentToolCapabilities(rootAvailable = true),
        )
        val names = (0 until tools.length()).map { index ->
            tools.getJSONObject(index).getJSONObject("function").getString("name")
        }
        assertEquals(names.size, names.toSet().size)
    }
}
