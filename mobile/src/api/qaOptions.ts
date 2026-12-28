import type { PageResult } from '@/http/types'
import type { MobileQaMaterialOption } from '@/api/qa'
import { http } from '@/http/http'

/** 复用学生资料列表接口，仅取当前课程可访问资料作为问答范围选项。 */
export async function fetchMobileQaMaterialOptionsApi(courseId: string): Promise<MobileQaMaterialOption[]> {
  const all: MobileQaMaterialOption[] = []
  for (let page = 1; page <= 50; page += 1) {
    const res = await http<PageResult<MobileQaMaterialOption>>({
      url: `/api/mobile/courses/${encodeURIComponent(courseId)}/materials`,
      method: 'GET',
      query: { pageNo: page, pageSize: 100 },
      hideErrorToast: true,
    })
    all.push(...res.list)
    if (all.length >= res.total || res.list.length === 0)
      break
  }
  return all
}
