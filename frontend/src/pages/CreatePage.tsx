import { useNavigate } from 'react-router'
import { GroupBuyForm } from '../features/groupbuy/form/GroupBuyForm'
import { useCreateGroupBuy } from '../features/groupbuy/form/useGroupBuyMutations'
import { BackLink, Layout, TitleRow } from '../shared/ui'

export default function CreatePage() {
  const create = useCreateGroupBuy()
  const navigate = useNavigate()
  return (
    <Layout>
      <TitleRow back={<BackLink to="/" label="닫기" icon="close" />}>공구 열기</TitleRow>
      {/* replace: 상세에서 뒤로 가면 다 쓴 폼이 아니라 온 곳으로 */}
      <GroupBuyForm submitLabel="공구 열기" onSubmit={async (body) => navigate(`/groupbuys/${(await create.mutateAsync(body)).id}`, { replace: true })} />
    </Layout>
  )
}
