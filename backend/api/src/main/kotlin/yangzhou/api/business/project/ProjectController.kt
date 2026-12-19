package yangzhou.api.business.project

import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import yangzhou.api.guard.LoginOnly

@RestController
@RequestMapping("/api")
class ProjectController(
    private val service: ProjectService,
    private val excelExportService: ExcelExportService,
    private val feasibilityService: yangzhou.api.business.feasibility.FeasibilityService,
    private val projectGuard: yangzhou.api.guard.ProjectGuard,
    private val metaService: ProjectMetaService,
    private val chromeService: ProjectChromeService,
) {
    /** 矩阵行 25:建项目 = admin ∨ editor-anywhere(创建即管在 service 落 creator editor 行)。 */
    @PostMapping("/projects")
    @ResponseStatus(HttpStatus.CREATED)
    fun create(
        @Valid @RequestBody request: CreateProjectRequest,
    ): ProjectService.ProjectDto {
        projectGuard.requireEditorAnywhere()
        return service.create(request.key.trim(), request.name.trim())
    }

    @LoginOnly
    @GetMapping("/projects")
    fun list(): List<ProjectService.ProjectDto> = service.list()

    /** 矩阵行 7/8:直访 requireMember(NotFound 先于 403,守卫内解析)。 */
    @GetMapping("/projects/{key}")
    fun get(
        @PathVariable key: String,
    ): ProjectService.ProjectDto {
        projectGuard.requireMember(key)
        return service.get(key)
    }

    /** YPJ-580 S2(spec 0344):详情页首屏项目级 7 项一次取回。 */
    @GetMapping("/projects/{key}/meta")
    fun meta(
        @PathVariable key: String,
    ): ProjectMetaService.ProjectMetaDto {
        projectGuard.requireMember(key)
        return metaService.get(key)
    }

    /** YPJ-582 S3(spec 0348):项目页常驻外壳一次取回(侧栏导航树 + release 列表 + 本项目是否已收藏)。 */
    @GetMapping("/projects/{key}/chrome")
    fun chrome(
        @PathVariable key: String,
    ): ProjectChromeService.ProjectChromeDto {
        projectGuard.requireMember(key)
        return chromeService.get(key)
    }

    /** YPJ-151:项目设置(release/milestone 启停);null=不改。 */
    @PatchMapping("/projects/{key}/settings")
    fun updateSettings(
        @PathVariable key: String,
        @RequestBody request: UpdateProjectSettingsRequest,
    ): ProjectService.ProjectDto {
        projectGuard.requireEditor(key) // spec 0284 §3.2.5(W1)
        return service.updateSettings(key, request)
    }

    @GetMapping("/projects/{key}/deletion-preview")
    fun deletionPreview(
        @PathVariable key: String,
    ): ProjectService.DeletionPreviewDto {
        projectGuard.requireMember(key)
        return service.deletionPreview(key)
    }

    /** YPJ-60:物理删除项目及从属数据;防护在 CLI 层(dry-run 默认,--force 才调)。 */
    @DeleteMapping("/projects/{key}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(
        @PathVariable key: String,
    ) = service.delete(key)

    @GetMapping("/projects/{key}/gantt")
    fun gantt(
        @PathVariable key: String,
        @RequestParam(defaultValue = "board") scope: String,
        @RequestParam(required = false) scopeIds: String?,
    ): ProjectService.GanttDto {
        projectGuard.requireMember(key) // 行 6/7 读门(spec 0182)
        return service.gantt(key, scope, scopeIds)
    }

    @GetMapping("/projects/{key}/export.xlsx")
    fun exportXlsx(
        @PathVariable key: String,
        response: jakarta.servlet.http.HttpServletResponse,
    ) {
        projectGuard.requireMember(key) // 行 6/7 读门(spec 0182)
        val file = excelExportService.export(key)
        response.contentType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        response.setHeader("Content-Disposition", "attachment; filename=\"${file.filename}\"")
        response.outputStream.write(file.bytes)
    }
}
