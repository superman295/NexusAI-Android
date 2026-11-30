package com.phoneuse.browser

/** Pure JavaScript string/script helpers for the isolated WebView automation bridge. */
object BrowserJs {
    fun quote(value: String): String = buildString(value.length + 8) {
        append('"')
        value.forEach { ch ->
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 32) append(String.format("\\u%04x", ch.code)) else append(ch)
            }
        }
        append('"')
    }

    fun click(selector: String): String =
        "(function(){var el=document.querySelector(${quote(selector)});if(!el)return 'ERROR: selector not found';el.scrollIntoView({block:'center'});el.click();return 'clicked: '+String(el.innerText||el.value||el.tagName).slice(0,120);})()"

    fun fill(selector: String, value: String): String =
        "(function(){var el=document.querySelector(${quote(selector)});if(!el)return 'ERROR: selector not found';el.scrollIntoView({block:'center'});el.focus();el.value=${quote(value)};el.dispatchEvent(new Event('input',{bubbles:true}));el.dispatchEvent(new Event('change',{bubbles:true}));return 'filled: '+String(el.name||el.id||el.tagName).slice(0,120);})()"

    const val EXTRACT_TEXT =
        "(function(){return 'URL: '+location.href+'\\nTITLE: '+document.title+'\\n\\n'+String((document.body&&document.body.innerText)||'').slice(0,20000);})()"
    const val LINKS =
        "(function(){return Array.from(document.querySelectorAll('a[href]')).slice(0,80).map(function(a,i){return i+': '+String(a.innerText||a.href).trim().slice(0,100)+' -> '+a.href}).join('\\n');})()"
    const val HTML =
        "(function(){return String(document.documentElement&&document.documentElement.outerHTML||'').slice(0,30000);})()"
}
