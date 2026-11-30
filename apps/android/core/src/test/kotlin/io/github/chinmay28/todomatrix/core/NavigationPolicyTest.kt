package io.github.chinmay28.todomatrix.core

import org.junit.Assert.assertEquals
import org.junit.Test

class NavigationPolicyTest {
    private val server = ServerOrigin.parse("https://todo.example.com").getOrThrow()

    private fun check(url: String, want: Navigation) = assertEquals(url, want, NavigationPolicy.decide(url, server))

    @Test
    fun theServersOwnPagesStayInTheApp() {
        check("https://todo.example.com/", Navigation.IN_APP)
        check("https://todo.example.com/#add=do", Navigation.IN_APP)
        check("https://TODO.example.com:443/assets/index.js", Navigation.IN_APP)
        check("blob:https://todo.example.com/0b1c", Navigation.IN_APP)
        check("data:application/json;base64,AAAA", Navigation.IN_APP)
        check("about:blank", Navigation.IN_APP)
    }

    @Test
    fun otherSitesGoToThePhone() {
        check("https://github.com/chinmay28/todo-matrix", Navigation.EXTERNAL)
        // Same host, not the same origin.
        check("http://todo.example.com/", Navigation.EXTERNAL)
        check("https://todo.example.com:8443/", Navigation.EXTERNAL)
        check("https://evil@todo.example.com/", Navigation.EXTERNAL)
        check("https://todo.example.com.evil.example/", Navigation.EXTERNAL)
        check("mailto:someone@example.com", Navigation.EXTERNAL)
        check("market://details?id=x", Navigation.EXTERNAL)
    }

    @Test
    fun intentUrlsAreTheirOwnCase() {
        check("intent://x#Intent;scheme=https;package=com.example;end", Navigation.INTENT)
    }

    @Test
    fun dangerousSchemesAreBlocked() {
        check("javascript:alert(1)", Navigation.BLOCK)
        check("file:///data/data/io.github.chinmay28.todomatrix/app_webview", Navigation.BLOCK)
        check("content://com.android.contacts/contacts", Navigation.BLOCK)
        check("about:config", Navigation.BLOCK)
        check("weird", Navigation.BLOCK)
        check("", Navigation.BLOCK)
    }
}
