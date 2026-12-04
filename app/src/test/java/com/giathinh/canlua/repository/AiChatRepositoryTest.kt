package com.giathinh.canlua.repository

import com.giathinh.canlua.data.remote.HttpClient
import com.giathinh.canlua.data.remote.ai.ChatMessage
import com.giathinh.canlua.data.remote.ai.ProxyAiRequest
import com.giathinh.canlua.data.remote.ai.ProxyAiResponse
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GetTokenResult
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiChatRepositoryTest {

    @Test
    fun `chat fails closed when proxy url is blank or non-https`() = runTest {
        val auth = mockk<FirebaseAuth>(relaxed = true)
        val httpClient = mockk<HttpClient>(relaxed = true)

        val repoBlank = AiChatRepository(httpClient = httpClient, auth = auth, proxyUrlProvider = { "" })
        val repoHttp = AiChatRepository(
            httpClient = httpClient,
            auth = auth,
            proxyUrlProvider = { "http://insecure.example.com/exec" }
        )

        assertTrue(repoBlank.chat(listOf(ChatMessage("user", "Xin chào"))).isFailure)
        assertTrue(repoHttp.chat(listOf(ChatMessage("user", "Xin chào"))).isFailure)
        verify(exactly = 0) { auth.currentUser }
    }

    @Test
    fun `chat fails closed when user is not signed in`() = runTest {
        val auth = mockk<FirebaseAuth>()
        every { auth.currentUser } returns null
        val httpClient = mockk<HttpClient>(relaxed = true)
        val repo = AiChatRepository(
            httpClient = httpClient,
            auth = auth,
            proxyUrlProvider = { "https://script.google.com/macros/s/test/exec" }
        )

        val result = repo.chat(listOf(ChatMessage("user", "Giá lúa hôm nay?")))

        assertTrue(result.isFailure)
    }

    @Test
    fun `chat sends Firebase idToken to HTTPS proxy and parses response`() = runTest {
        val tokenResult = mockk<GetTokenResult>()
        every { tokenResult.token } returns "firebase-id-token-xyz"
        val user = mockk<FirebaseUser>()
        every { user.getIdToken(false) } returns Tasks.forResult(tokenResult)
        val auth = mockk<FirebaseAuth>()
        every { auth.currentUser } returns user

        val capturedUrls = mutableListOf<String>()
        val capturedBodies = mutableListOf<ProxyAiRequest>()
        val httpClient = mockk<HttpClient>()
        every {
            httpClient.postJson(
                url = capture(capturedUrls),
                body = capture(capturedBodies),
                responseClass = ProxyAiResponse::class.java,
                headers = any()
            )
        } returns ProxyAiResponse(
            ok = true,
            content = "Bà con nên kiểm tra ẩm độ trước khi cân.",
            finishReason = "stop"
        )

        val proxyUrl = "https://script.google.com/macros/s/demo/exec"
        val repo = AiChatRepository(
            httpClient = httpClient,
            auth = auth,
            proxyUrlProvider = { proxyUrl }
        )

        val result = repo.chat(listOf(ChatMessage("user", "Khi nào cắt lúa?")))

        assertTrue(result.isSuccess)
        assertEquals("Bà con nên kiểm tra ẩm độ trước khi cân.", result.getOrNull())
        assertEquals(listOf(proxyUrl), capturedUrls)
        assertEquals("openrouter", capturedBodies.single().action)
        assertEquals("firebase-id-token-xyz", capturedBodies.single().idToken)
    }
}
