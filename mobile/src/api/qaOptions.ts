import type { PageResult } from '@/http/types'
import type { MobileQaMaterialOption } from '@/api/qa'
import { http } from '@/http/http'

/** 复用学生资料列表接口，仅取当前课程可访问资料作为问答范围选项。 */
export async function fetchMobileQaMaterialOptionsApi(
  courseId: string,
  shouldContinue: () => boolean = () => true,
): Promise<MobileQaMaterialOption[]> {
  const all: MobileQaMaterialOption[] = []
  const seen = new Set<string>()
  let page = 1
  while (shouldContinue()) {
    const res = await http<PageResult<MobileQaMaterialOption>>({
      url: `/api/mobile/courses/${encodeURIComponent(courseId)}/materials`,
      method: 'GET',
      query: { pageNo: page, pageSize: 100 },
      hideErrorToast: true,
    })
    if (!Array.isArray(res?.list))
      throw new Error('资料列表响应格式异常')
    for (const item of res.list) {
      if (!item?.id || seen.has(item.id))
        continue
      seen.add(item.id)
      all.push(item)
    }
    if (!shouldContinue())
      return all
    if (res.list.length === 0 || all.length >= res.total)
      break
    const totalPages = Math.max(1, Math.ceil(res.total / 100))
    if (page >= totalPages)
      break
    page += 1
  }
  return all
}
