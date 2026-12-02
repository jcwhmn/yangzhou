package yangzhou.api.business.itemtype

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** YPJ-342(spec 0211):data class 全量构造逐字段赋值 + 缺省构造默认值。 */
class ItemTypeDtoTest {
    @Test
    fun `全量构造 ItemTypeDto 逐字段赋值`() {
        val dto = ItemTypeService.ItemTypeDto(typeKey = "bug", name = "缺陷")
        assertEquals("bug", dto.typeKey)
        assertEquals("缺陷", dto.name)
    }

    @Test
    fun `缺省构造 CreateItemTypeRequest 全为 null`() {
        val request = ItemTypeService.CreateItemTypeRequest(typeKey = null, name = null)
        assertNull(request.typeKey)
        assertNull(request.name)
    }

    @Test
    fun `全量构造 CreateItemTypeRequest 逐字段赋值`() {
        val request = ItemTypeService.CreateItemTypeRequest(typeKey = "bug", name = "缺陷")
        assertEquals("bug", request.typeKey)
        assertEquals("缺陷", request.name)
    }

    @Test
    fun `缺省构造 UpdateItemTypeRequest name 为 null`() {
        assertNull(ItemTypeService.UpdateItemTypeRequest(name = null).name)
    }

    @Test
    fun `全量构造 UpdateItemTypeRequest 赋值`() {
        assertEquals("任务", ItemTypeService.UpdateItemTypeRequest(name = "任务").name)
    }
}
