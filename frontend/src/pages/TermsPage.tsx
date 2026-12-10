import { TermsText } from '../features/terms/TermsText'
import { Layout } from '../shared/ui'
import s from './PrivacyPage.module.css'

/** 이용약관(016). 로그인 없이 볼 수 있다 */
export default function TermsPage() {
  return (
    <Layout>
      <article className={s.policy}>
        <TermsText />
      </article>
    </Layout>
  )
}
