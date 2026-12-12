package addfilesfast

import kotlin.test.Test
import kotlin.test.assertFailsWith

class NameValidatorTest {
    @Test
    fun `accepts ordinary paths`() {
        NameValidator.validate("scripts/app.js")
        NameValidator.validate(".gitignore")
        NameValidator.validate("folder/")
    }

    @Test
    fun `rejects reserved names in any segment`() {
        assertFailsWith<IllegalArgumentException> { NameValidator.validate("con") }
        assertFailsWith<IllegalArgumentException> { NameValidator.validate("lpt1.txt") }
        assertFailsWith<IllegalArgumentException> { NameValidator.validate("aux/file.txt") }
    }

    @Test
    fun `rejects invalid characters and parent references`() {
        assertFailsWith<IllegalArgumentException> { NameValidator.validate("what?.txt") }
        assertFailsWith<IllegalArgumentException> { NameValidator.validate("a|b.txt") }
        assertFailsWith<IllegalArgumentException> { NameValidator.validate("../escape.txt") }
    }
}
