package com.bookk.core.service

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.ktor.openapi.JsonSchema
import io.ktor.openapi.JsonSchemaInference
import io.ktor.openapi.KotlinxJsonSchemaInference
import io.ktor.openapi.ReferenceOr
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import kotlin.reflect.typeOf
import kotlin.time.Instant

internal class ProtoBufSchemaInferenceTest {

    @Serializable
    enum class SampleStatus {
        @ProtoNumber(0)
        OPEN,

        @ProtoNumber(3)
        CLOSED,
    }

    @Serializable
    data class SampleChild(
        @ProtoNumber(2) val label: String,
    )

    @Serializable
    data class SampleMessage(
        @ProtoNumber(1) val name: String,
        @ProtoNumber(7) val closedAt: Instant?,
        @ProtoNumber(4) val child: SampleChild,
        @ProtoNumber(5) val children: List<SampleChild>,
        @ProtoNumber(6) val status: SampleStatus,
    )

    @Serializable
    data class JsonOnly(
        val name: String,
    )

    private class SutFixture {
        val base = JsonSchemaInference { KotlinxJsonSchemaInference.buildSchema(it).copy(title = "Built by base") }
        val sut = ProtoBufSchemaInference(base)
    }

    @Test
    fun `should describe a scalar property with its protobuf field number`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val schema = fixture.sut.buildSchema(typeOf<SampleMessage>())

        then()
        assertEquals("Protobuf field 1", schema.property("name").description)
        assertEquals("Protobuf field 7", schema.property("closedAt").description)
    }

    @Test
    fun `should number an object property on a wrapper so the shared object schema stays unnumbered`() =
        runUnitTest {
            given()
            val fixture = SutFixture()

            whenn()
            val schema = fixture.sut.buildSchema(typeOf<SampleMessage>())

            then()
            val child = schema.property("child")
            assertEquals("Protobuf field 4", child.description)
            val wrapped = (child.allOf!!.single() as ReferenceOr.Value).value
            assertNull(wrapped.description)
            assertEquals("Protobuf field 2", wrapped.property("label").description)
        }

    @Test
    fun `should number the properties of list items`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val schema = fixture.sut.buildSchema(typeOf<SampleMessage>())

        then()
        val children = schema.property("children")
        assertEquals("Protobuf field 5", children.description)
        val item = (children.items as ReferenceOr.Value).value
        assertEquals("Protobuf field 2", item.property("label").description)
    }

    @Test
    fun `should list the protobuf number of every enum value`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val schema = fixture.sut.buildSchema(typeOf<SampleMessage>())

        then()
        assertEquals("Protobuf field 6. Protobuf values: OPEN 0, CLOSED 3", schema.property("status").description)
    }

    @Test
    fun `should number the schema the wrapped inference builds`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val schema = fixture.sut.buildSchema(typeOf<SampleMessage>())

        then()
        assertEquals("Built by base", schema.title)
        assertEquals("Protobuf field 1", schema.property("name").description)
    }

    @Test
    fun `should leave a type without protobuf numbers undescribed`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val schema = fixture.sut.buildSchema(typeOf<JsonOnly>())

        then()
        assertNull(schema.property("name").description)
    }

    private fun JsonSchema.property(name: String): JsonSchema {
        return (properties!!.getValue(name) as ReferenceOr.Value).value
    }
}
