package dev.agypocket.app.ui.preview

import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

internal class ProjectPreviewQa(private val origin: String) {
    private val visible =
        "const visible=(e)=>!!(e.getClientRects().length && getComputedStyle(e).visibility === 'visible');"
    private val shape = """
        const items=Array.from(document.querySelectorAll('h1,h2,h3,button,a,input,textarea,label,[role=button]'))
          .filter(visible).slice(0,30);
        return {title:document.title.slice(0,160),content:items.map(e=>{
          const tag=e.tagName.toLowerCase(), type=e.type || '';
          if (tag==='input' && ['password','file','hidden'].includes(type)) return null;
          return {tag,id:e.id.slice(0,90), label:(e.innerText || e.getAttribute('aria-label') ||
             e.getAttribute('placeholder') || '').trim().slice(0,150)};
        }).filter(Boolean)};
    """.trimIndent()

    /** Fixed code only. Selectors and data are encoded strings, never evaluated as source. */
    fun inspect(view: WebView, callback: (String) -> Unit) = execute(view, shape) { payload ->
        val value = runCatching { JSONObject(payload) }.getOrNull()
        val lines = value?.optJSONArray("content") ?: JSONArray()
        val title = value?.optString("title").orEmpty()
        callback(buildString {
            appendLine(if (title.isNotBlank()) "页面：$title" else "页面结构")
            for (i in 0 until lines.length()) {
                val item=lines.optJSONObject(i) ?: continue
                append(item.optString("tag"))
                val id=item.optString("id")
                if (id.isNotEmpty()) append(" #").append(id)
                val label=item.optString("label")
                if (label.isNotEmpty()) append(" · ").append(label)
                appendLine()
            }
            if (lines.length() == 0) append("没有找到可见的标题或控件。")
        })
    }

    fun click(view: WebView, selector: String, callback: (String) -> Unit) =
        action(view, selector, """
            if (!e.matches('button, [role=button], input[type=button], input[type=submit], input[type=checkbox]') ||
                e.disabled || e.closest('a[href]')) return '仅可点击当前项目内可见且启用的按钮或复选框。';
            e.click(); return '已点测试控件，请检查页面结果。';
        """.trimIndent(), callback)

    fun fill(view: WebView, selector: String, value: String, callback: (String) -> Unit) =
        action(view, selector, """
            if (!e.matches('input:not([type]), input[type=text], input[type=search], input[type=email], input[type=number], textarea') ||
                e.readOnly || e.disabled) return '只能填写可见的文本测试字段，不接触密码或文件。';
            const proto = e.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
            Object.getOwnPropertyDescriptor(proto,'value').set.call(e,${JSONObject.quote(value.take(500))});
            e.dispatchEvent(new Event('input',{bubbles:true})); e.dispatchEvent(new Event('change',{bubbles:true}));
            return '测试文字已填入。';
        """.trimIndent(), callback)

    private fun action(view: WebView, selector: String, body: String, callback: (String) -> Unit) {
        val trimmed = selector.trim()
        if (trimmed.isEmpty() || trimmed.length > 120 ||
            !Regex("""[#.a-zA-Z0-9_-]+""").matches(trimmed)) {
            callback("请输入控件的简单选择器，例如 #submit 或 .test-input。")
            return
        }
        val quoted = JSONObject.quote(trimmed)
        execute(view, "const nodes=Array.from(document.querySelectorAll($quoted)).filter(visible);" +
            "if (nodes.length !== 1) return '需要匹配一个可见控件。'; const e=nodes[0]; $body", callback)
    }

    private fun execute(view: WebView, script: String, callback: (String) -> Unit) {
        val prefix = "(function(){if(location.origin!==${JSONObject.quote(origin)}) return null; " + visible
        view.evaluateJavascript("$prefix $script })()") { raw ->
            when (val parsed = runCatching { JSONTokener(raw.orEmpty()).nextValue() }.getOrNull()) {
                is String -> callback(parsed.take(7000))
                is JSONObject -> callback(parsed.toString().take(12000))
                else -> callback("当前页面不可检查。")
            }
        }
    }
}
