import MarkdownIt from 'markdown-it'
import DOMPurify from 'dompurify'

const md = new MarkdownIt({
  html: false,
  linkify: true,
  breaks: true,
})

/**
 * 将 AI Copilot 回复渲染为安全 HTML，并把内联 `[K1]` / `[K2]` 标记转换为可点击的引用胶囊按钮。
 */
export function renderCopilotMarkdown(raw: string): string {
  if (!raw) return ''
  const html = md.render(raw)
  const withCitations = html.replace(
    /\[(K\d+)\]/g,
    '<button type="button" class="citation-chip" data-citation-key="$1" title="查看规则来源 $1">$1</button>',
  )
  return DOMPurify.sanitize(withCitations, {
    ADD_ATTR: ['data-citation-key', 'type', 'title'],
  })
}
