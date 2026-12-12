package addfilesfast

import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TemplateEngineTest {
    @TempDir
    lateinit var root: Path

    private val project get() = ProjectInfo(root.resolve("App"), "My.App", null)
    private val mvcProject get() = project.copy(mvcNamespace = "Microsoft.AspNetCore.Mvc")

    private fun render(relative: String, info: ProjectInfo = project): RenderedTemplate? {
        val file = root.resolve(relative)
        return TemplateEngine.render(file, info, TemplateEngine.sourcesFor(file.parent))
    }

    @Test
    fun `class template gets namespace from project and folders, without a BOM`() {
        val result = render("App/Data/Sub-Folder/Customer.cs")!!
        assertTrue(result.text.startsWith("using System;"), "BOM or stray text at start")
        assertTrue("namespace My.App.Data.SubFolder" in result.text)
        assertTrue("public class Customer" in result.text)
        assertFalse('$' in result.text)
        assertFalse('\r' in result.text)
        assertEquals(' ', result.text[result.caretOffset - 1])
    }

    @Test
    fun `interface, enum and controller variants`() {
        assertTrue("public interface IThing" in render("App/IThing.cs")!!.text)
        assertTrue("public enum ColourEnum" in render("App/ColourEnum.cs")!!.text)
        assertTrue("public class HomeController" in render("App/HomeController.cs")!!.text)
        assertFalse(": Controller" in render("App/HomeController.cs")!!.text)
        val mvc = render("App/HomeController.cs", mvcProject)!!.text
        assertTrue("using Microsoft.AspNetCore.Mvc;" in mvc && ": Controller" in mvc)
    }

    @Test
    fun `exact file name match`() {
        assertTrue(render("App/package.json")!!.text.contains("\"name\""))
    }

    @Test
    fun `unknown extension gives no template`() {
        assertNull(render("App/notes.xyz"))
        assertNull(render("App/Makefile"))
    }

    @Test
    fun `missing namespace falls back to MyNamespace`() {
        val result = render("Customer.cs", ProjectInfo(null, null, null))!!
        assertTrue("namespace MyNamespace\n" in result.text)
    }

    @Test
    fun `local templates win, convention matches and nearer folders win`() {
        root.resolve(".templates").createDirectories().resolve("repository.txt").writeText("outer {itemname}")
        root.resolve("App/.templates").createDirectories().resolve("repository.txt").writeText("inner {itemname} in {namespace}$")
        root.resolve("App/.templates/.cs.txt").writeText("custom cs {itemname}")

        val repo = render("App/Data/CustomerRepository.cs")!!
        assertEquals("inner CustomerRepository in My.App.Data", repo.text)
        assertEquals(repo.text.length, repo.caretOffset)

        assertEquals("custom cs Plain", render("App/Plain.cs")!!.text)
        // A local .cs.txt with no .cs-interface.txt beside it falls back to itself.
        assertEquals("custom cs IPlain", render("App/IPlain.cs")!!.text)
    }

    @Test
    fun `project locator reads RootNamespace and MVC references`() {
        val dir = root.resolve("Web").createDirectories()
        dir.resolve("My-Web.csproj").writeText("""<Project Sdk="Microsoft.NET.Sdk.Web"></Project>""")
        val info = ProjectLocator.locate(dir.resolve("Controllers"), root)
        assertEquals("MyWeb", info.rootNamespace)
        assertEquals("Microsoft.AspNetCore.Mvc", info.mvcNamespace)
        assertEquals(dir, info.projectDir)

        dir.resolve("My-Web.csproj").writeText("<Project><PropertyGroup><RootNamespace>Acme.Web</RootNamespace></PropertyGroup></Project>")
        val plain = ProjectLocator.locate(dir, root)
        assertEquals("Acme.Web", plain.rootNamespace)
        assertNull(plain.mvcNamespace)
    }
    @Test
    fun `project outside the solution folder is still found`() {
        val lib = root.resolve("shared/Lib").createDirectories()
        lib.resolve("Lib.csproj").writeText("<Project></Project>")
        val solution = root.resolve("app").createDirectories()
        solution.resolve("App.sln").writeText("")

        val info = ProjectLocator.locate(lib.resolve("Models/Deep"), solution)
        assertEquals("Lib", info.rootNamespace)
        assertEquals(lib, info.projectDir)
        assertEquals(solution, ProjectLocator.findSolutionDir(solution.resolve("src/Thing")))
        assertNull(ProjectLocator.findSolutionDir(lib))
    }
}
