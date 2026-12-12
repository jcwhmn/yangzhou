package yangzhou.api.business.attachment

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.Environment
import yangzhou.api.config.AttachmentProperties

/** spec 0284 §3.7(H12):prod(非 dev/test)附件凭据缺失或内置默认 → 启动即拒(对齐 JWT 护栏,YPJ-117);纯函数便于单测。 */
internal fun requireExplicitAttachmentCredentials(
    activeProfiles: Collection<String>,
    props: AttachmentProperties,
) {
    if (activeProfiles.any { it == "test" || it == "dev" }) return
    val defaulted =
        props.accessKey.isBlank() ||
            props.secretKey.isBlank() ||
            props.accessKey == "rustfsadmin" ||
            props.secretKey == "rustfsadmin"
    if (props.enabled && defaulted) {
        throw IllegalStateException("附件存储凭据未显式注入:请设置 YANGZHOU_ATTACHMENT_ACCESS_KEY/SECRET_KEY(dev/test profile 豁免)")
    }
}

/** YPJ-50:enabled=true 注册 S3 驱动;false/缺省注册占位(调用即 400)。 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AttachmentProperties::class)
class AttachmentConfig {
    @Bean
    @ConditionalOnProperty(prefix = "yangzhou.attachment", name = ["enabled"], havingValue = "true")
    fun s3ObjectStorage(
        props: AttachmentProperties,
        profiles: Environment,
    ): S3ObjectStorage {
        requireExplicitAttachmentCredentials(profiles.activeProfiles.toList(), props)
        return S3ObjectStorage(props)
    }

    @Bean
    @ConditionalOnProperty(
        prefix = "yangzhou.attachment",
        name = ["enabled"],
        havingValue = "false",
        matchIfMissing = true,
    )
    fun disabledObjectStorage(): DisabledObjectStorage = DisabledObjectStorage()
}
