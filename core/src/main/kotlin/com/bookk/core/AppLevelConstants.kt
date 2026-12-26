package com.bookk.core

object AppLevelConstants {
    const val APP_NAME = "BookkMe"
    const val SERIALIZER = SupportedSerializers.PROTOBUF.STR

    val domainName: String
        get() = System.getenv("APPLICATION_DOMAIN_NAME").orEmpty()
    val siteDomainName: String
        get() = System.getenv("APPLICATION_SITE_DOMAIN_NAME").orEmpty()
    val passkeyExtraOrigins: String
        get() = System.getenv("APPLICATION_PASSKEY_EXTRA_ORIGINS").orEmpty()
    val serviceName: String
        get() = System.getenv("APPLICATION_SERVICE_NAME").orEmpty()
    val serviceHostName: String
        get() = System.getenv("APPLICATION_SERVICE_HOSTNAME").orEmpty()
    val serviceVersion: String
        get() = System.getenv("APPLICATION_SERVICE_VERSION").orEmpty()
    val cacheHost: String
        get() = System.getenv("APPLICATION_REDIS_HOSTS")
    val cachePort: String
        get() = System.getenv("APPLICATION_REDIS_PORT")
    val cachePass: String
        get() = System.getenv("APPLICATION_REDIS_PASSWORD")
    val eventStreamingHost: String
        get() = System.getenv("APPLICATION_KAFKA_HOSTS")
    val servicePort: Int
        get() = System.getenv("APPLICATION_SERVICE_PORT").toInt()
    val dbUrl: String
        get() = System.getenv("APPLICATION_DB_URL")
    val dbPort: String
        get() = System.getenv("APPLICATION_DB_PORT")
    val dbUsername: String
        get() = System.getenv("APPLICATION_DB_USER")
    val dbPassword: String
        get() = System.getenv("APPLICATION_DB_PASSWORD")
    val dbPoolSize: Int
        get() = System.getenv("APPLICATION_DB_POOL_SIZE")?.toIntOrNull() ?: 10
    val signingKeyEncryptionKey: String
        get() = readSecretFile("APPLICATION_SIGNING_KEY_ENCRYPTION_KEY").orEmpty()
    val firebasePrivateKey: String
        get() = readSecretFile("APPLICATION_FIREBASE_KEY").orEmpty()

    sealed interface SupportedSerializers {
        data object JSON : SupportedSerializers {
            const val STR = "JSON"
        }

        data object PROTOBUF : SupportedSerializers {
            const val STR = "PROTOBUF"
        }
    }
}
