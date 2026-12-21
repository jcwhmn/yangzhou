package yangzhou.api.error

/** 业务异常族:service fail-fast,HTTP 映射集中处理。 */
class NotFoundException(
    message: String,
) : RuntimeException(message)

class ConflictException(
    message: String,
) : RuntimeException(message)

/** YPJ-612(spec 0373 §3.5):带字段级错误(fields 键 = 请求字段名);形状与 Bean Validation 的 400 一致。 */
class BadRequestException(
    message: String,
    val fields: Map<String, String>? = null,
) : RuntimeException(message)

class ForbiddenException(
    message: String,
) : RuntimeException(message)

class GoneException(
    message: String,
) : RuntimeException(message)

/** YPJ-450(spec 0284 §3.5):登录限流超限。 */
class TooManyRequestsException(
    message: String,
) : RuntimeException(message)
