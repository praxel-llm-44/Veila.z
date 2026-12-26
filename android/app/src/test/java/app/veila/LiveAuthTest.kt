package app.veila

import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The app's own sign-up and sign-in code, against the local server and the stand-in database:
 * no confirmation mail is ever needed, and an account opened the old way (never confirmed)
 * signs in with the right password, never with a wrong one.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [34])
class LiveAuthTest(private val n: Int) {
    companion object {
        @JvmStatic @ParameterizedRobolectricTestRunner.Parameters(name = "account {0}")
        fun data(): List<Array<Any>> = (1..40).map { arrayOf<Any>(it) }
        const val SB = "http://127.0.0.1:54321"
    }

    private val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val live = System.getProperty("veila.live").orEmpty()
    private var oldSb = ""

    @Before fun setUp() {
        assumeTrue("no live server", live.isNotEmpty())
        Account.BASE = live; RemoteSync.BASE = live
        oldSb = Account.SUPABASE_URL; Account.SUPABASE_URL = SB
        PolicyStore.prefs(ctx).edit().clear().commit()
    }

    @After fun tearDown() { if (oldSb.isNotEmpty()) Account.SUPABASE_URL = oldSb }

    private fun mail(tag: String) = "app$tag$n.${System.nanoTime()}@example.com"

    @Test fun newAccountSignsInAtOnce() {
        val email = mail("new")
        assertTrue(Account.signUp(ctx, email, "Password123", "הורה $n"))
        assertTrue("signed in", Account.signedIn(ctx))
        val me = Account.api(ctx, "GET", "/api/me")
        assertTrue(me.has("user"))
        // Out and in again with the same details.
        Account.signOut(ctx)
        Account.signIn(ctx, email, "Password123")
        assertTrue(Account.signedIn(ctx))
    }

    @Test fun signUpTwiceWithSamePasswordJustSignsIn() {
        val email = mail("twice")
        Account.signUp(ctx, email, "Password123", "")
        Account.signOut(ctx)
        assertTrue(Account.signUp(ctx, email, "Password123", ""))
        assertTrue(Account.signedIn(ctx))
    }

    @Test fun signUpTwiceWithOtherPasswordIsClear() {
        val email = mail("other")
        Account.signUp(ctx, email, "Password123", "")
        Account.signOut(ctx)
        try { Account.signUp(ctx, email, "Different99", ""); fail("signed in with another password") }
        catch (e: Account.ApiError) { assertTrue(e.message!!, e.message!!.contains("כבר יש חשבון")) }
        assertTrue(!Account.signedIn(ctx))
    }

    private fun oldUnconfirmed(email: String) {
        Account.call("POST", "$SB/auth/v1/signup?unconfirmed=1", JSONObject().put("email", email).put("password", "Password123"), mapOf("apikey" to "x"))
    }

    @Test fun oldUnconfirmedAccountSignsIn() {
        val email = mail("old")
        oldUnconfirmed(email)
        Account.signIn(ctx, email, "Password123")
        assertTrue(Account.signedIn(ctx))
        assertTrue(Account.api(ctx, "GET", "/api/me").has("user"))
    }

    @Test fun oldUnconfirmedWrongPasswordStaysOut() {
        val email = mail("oldwrong")
        oldUnconfirmed(email)
        try { Account.signIn(ctx, email, "nope-nope"); fail("signed in with a wrong password") }
        catch (e: Account.ApiError) { assertEquals("invalid_credentials", e.code) }
        assertTrue(!Account.signedIn(ctx))
    }

    @Test fun parentOnChildPhoneOldAccount() {
        val email = mail("transient")
        oldUnconfirmed(email)
        val s = Account.signInTransient(email, "Password123")
        assertTrue(s.access.isNotEmpty())
        assertTrue("transient sign-in kept a session", !Account.signedIn(ctx))
    }

    @Test fun badEmailIsHebrew() {
        try { Account.signUp(ctx, "not-an-email", "Password123", ""); fail() }
        catch (e: Account.ApiError) { assertEquals("האימייל לא תקין", e.message) }
    }
}
