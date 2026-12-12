package yangzhou.api.guard

/**
 * YPJ-452(spec 0284 §3.8):显式声明「仅需登录(JWT 认证墙)即完成守卫」的端点。
 *
 * 架构测试(EndpointGuardArchTest)对白名单外端点要求:字节码可追溯到 require*(角色/项目守卫)、
 * MemberService.current()(登录身份)或 WorkspaceService.required()(工作区上下文)之一;
 * 纯登录墙、无上述调用痕迹的 handler 必须标此注解,否则测试红。
 */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
annotation class LoginOnly
