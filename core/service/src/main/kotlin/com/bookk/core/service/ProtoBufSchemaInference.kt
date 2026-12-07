package com.bookk.core.service

import io.ktor.openapi.AdditionalProperties
import io.ktor.openapi.JsonSchema
import io.ktor.openapi.JsonSchemaInference
import io.ktor.openapi.KotlinxJsonSchemaInference
import io.ktor.openapi.ReferenceOr
import io.ktor.server.routing.Route
import io.ktor.server.routing.application
import io.ktor.server.routing.openapi.JsonSchemaAttributeKey
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.protobuf.ProtoNumber
import kotlinx.serialization.serializer
import kotlin.reflect.KType

internal fun Route.numberProtoBufFields() {
    val base = attributes.getOrNull(JsonSchemaAttributeKey)
        ?: application.attributes.getOrNull(JsonSchemaAttributeKey)
        ?: KotlinxJsonSchemaInference
    if (base !is ProtoBufSchemaInference) attributes.put(JsonSchemaAttributeKey, ProtoBufSchemaInference(base))
}

internal class ProtoBufSchemaInference(private val base: JsonSchemaInference) : JsonSchemaInference {

    override fun buildSchema(type: KType): JsonSchema {
        return base.buildSchema(type).numbered(serializer(type).descriptor)
    }

    private fun JsonSchema.numbered(descriptor: SerialDescriptor): JsonSchema {
        val described = descriptor.withoutInlineWrapper()
        return when (described.kind) {
            StructureKind.CLASS, StructureKind.OBJECT -> copy(
                properties = properties?.mapValues { (name, property) -> property.numbered(described, name) },
                oneOf = oneOf?.map { it.numbered(described) },
            )

            StructureKind.LIST -> copy(items = items?.numbered(described.getElementDescriptor(0)))

            StructureKind.MAP -> copy(additionalProperties = additionalProperties?.numbered(described))

            SerialKind.ENUM -> copy(description = withEnumNumbers(described))

            else -> this
        }
    }

    private fun ReferenceOr<JsonSchema>.numbered(descriptor: SerialDescriptor): ReferenceOr<JsonSchema> {
        return when (this) {
            is ReferenceOr.Value -> ReferenceOr.Value(value.numbered(descriptor))
            is ReferenceOr.Reference -> this
        }
    }

    private fun AdditionalProperties.numbered(descriptor: SerialDescriptor): AdditionalProperties {
        return when (this) {
            is AdditionalProperties.PSchema -> AdditionalProperties.PSchema(
                value.numbered(descriptor.getElementDescriptor(1)),
            )

            else -> this
        }
    }

    private fun ReferenceOr<JsonSchema>.numbered(parent: SerialDescriptor, name: String): ReferenceOr<JsonSchema> {
        val index = parent.getElementIndex(name)
        if (index < 0) return this
        val number = parent.getElementAnnotations(index).filterIsInstance<ProtoNumber>().firstOrNull()?.number
        val property = numbered(parent.getElementDescriptor(index))
        if (number == null) return property
        val label = "Protobuf field $number"
        return when (property) {
            is ReferenceOr.Reference -> wrapped(property, label)

            is ReferenceOr.Value -> if (property.value.title != null) {
                wrapped(property, label)
            } else {
                ReferenceOr.Value(property.value.copy(description = joined(label, property.value.description)))
            }
        }
    }

    private fun wrapped(schema: ReferenceOr<JsonSchema>, label: String): ReferenceOr<JsonSchema> {
        return ReferenceOr.Value(JsonSchema(allOf = listOf(schema), description = label))
    }

    private fun JsonSchema.withEnumNumbers(descriptor: SerialDescriptor): String? {
        val values = (0 until descriptor.elementsCount).mapNotNull { index ->
            descriptor.getElementAnnotations(index)
                .filterIsInstance<ProtoNumber>()
                .firstOrNull()
                ?.let { "${descriptor.getElementName(index)} ${it.number}" }
        }
        if (enum == null || values.isEmpty()) return description
        return joined(description, "Protobuf values: ${values.joinToString()}")
    }

    private fun joined(first: String?, second: String?): String? {
        return listOfNotNull(first, second).joinToString(". ").ifEmpty { null }
    }

    private fun SerialDescriptor.withoutInlineWrapper(): SerialDescriptor {
        return if (isInline) getElementDescriptor(0).withoutInlineWrapper() else this
    }
}
