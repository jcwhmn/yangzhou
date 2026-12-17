package yangzhou.api.business.attachment

import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary

/** YPJ-100:从 AttachmentApiTest 抽出的测试 fake,单测与集成两侧共用(集成 sourceSet 挂 test.output)。 */
class FakeObjectStorage : ObjectStorage {
    val puts = mutableListOf<Pair<String, String>>() // key to contentType
    val gets = mutableListOf<String>()
    val deletes = mutableListOf<String>()

    /** spec 0320:字节写记录(key, contentType, bytes);`objects` 同时供 get 读回。 */
    val bytePuts = mutableListOf<Triple<String, String, ByteArray>>()
    val objects = mutableMapOf<String, ByteArray>()
    val byteGets = mutableListOf<String>()

    override fun presignPut(
        key: String,
        contentType: String,
    ): String {
        puts += key to contentType
        return "http://fake/put/$key"
    }

    override fun presignGet(key: String): String {
        gets += key
        return "http://fake/get/$key"
    }

    override fun delete(key: String) {
        deletes += key
    }

    override fun get(key: String): ByteArray {
        byteGets += key
        return objects[key] ?: throw NoSuchElementException("no object: $key")
    }

    override fun put(
        key: String,
        bytes: ByteArray,
        contentType: String,
    ) {
        bytePuts += Triple(key, contentType, bytes)
        objects[key] = bytes
    }
}

@TestConfiguration(proxyBeanMethods = false)
class FakeStorageConfig {
    @Bean
    @Primary
    fun fakeObjectStorage(): FakeObjectStorage = FakeObjectStorage()
}
