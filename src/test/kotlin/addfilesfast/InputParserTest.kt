package addfilesfast

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.Test
import kotlin.test.assertEquals

class InputParserTest {
    // Expected values come from running the original C# GetParsedInput on the same inputs.
    @ParameterizedTest
    @CsvSource(
        delimiter = '\t',
        textBlock = """
file1.txt	file1.txt
'file1.txt, file2.txt'	file1.txt|file2.txt
.ignore	.ignore
'.ignore.(old,new)'	.ignore.old|.ignore.new
license	license
folder/	folder/
folder\	folder/
folder\file.txt	folder/file.txt
folder/.thing	folder/.thing
page.aspx.cs	page.aspx.cs
'widget-1.(html,js)'	widget-1.html|widget-1.js
'pages\home.(aspx, aspx.cs)'	pages/home.aspx|pages/home.aspx.cs
'home.(html,js), about.(html,js,css)'	home.html|home.js|about.html|about.js|about.css
'backup.2016.(old, new)'	backup.2016.old|backup.2016.new
'file.(txt,txt,,)'	file.txt
file_@#d+|%.3-2...3^&.txt	file_@#d+|%.3-2...3^&.txt""",
    )
    fun `matches the original parser`(input: String, expected: String) {
        // The last case has a '|' in the name itself, so compare it whole.
        val expectedList = if (input.startsWith("file_@")) listOf(expected) else expected.split('|')
        assertEquals(expectedList, InputParser.parse(input))
    }

    @Test
    fun `leading slashes are dropped and blank input gives nothing`() {
        assertEquals(listOf("a/b.cs"), InputParser.parse("/a/b.cs"))
        assertEquals(emptyList(), InputParser.parse("   "))
    }
}
