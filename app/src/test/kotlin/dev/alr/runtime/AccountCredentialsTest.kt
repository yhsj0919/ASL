package dev.alr.runtime

import org.junit.Assert.*
import org.junit.Test

class AccountCredentialsTest {
    @Test fun regularAccountAllowsUnicodePasswords() {
        val account = AccountCredentials("linux_user", "密码-example-123")
        assertEquals("linux_user", account.username)
        assertFalse(account.toString().contains(account.password))
    }
    @Test(expected = IllegalArgumentException::class)
    fun rootCannotBeProvisionedAsTheRegularAccount() { AccountCredentials("root", "example-password") }
    @Test(expected = IllegalArgumentException::class)
    fun accountCannotContainShellSyntax() { AccountCredentials("a;id", "example-password") }
    @Test(expected = IllegalArgumentException::class)
    fun passwordCannotBreakTheCredentialFrame() { AccountCredentials("alr", "example\npassword") }
    @Test(expected = IllegalArgumentException::class)
    fun shortPasswordsAreRejected() { AccountCredentials("alr", "short") }
}
