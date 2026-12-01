package dev.zonks.intellij.markdown

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.ui.jcef.JBCefApp
import dev.zonks.intellij.PngExport
import org.intellij.plugins.markdown.lang.psi.impl.MarkdownCodeFence
import org.intellij.plugins.markdown.lang.psi.impl.MarkdownFile

internal fun isDiagramLanguage(language: String?) = when (language?.trim()?.lowercase()) {
    "mermaid", "zonks" -> true
    else -> false
}

private fun MarkdownCodeFence.isDiagram() = isDiagramLanguage(fenceLanguage)

private fun MarkdownCodeFence.source(): String? {
    val escaper = createLiteralTextEscaper()
    val content = StringBuilder()
    return if (escaper.decode(escaper.relevantTextRange, content)) content.toString() else null
}

internal class ExportFencePngAction : DumbAwareAction() {
    override fun getActionUpdateThread() = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabledAndVisible = fence(e) != null && JBCefApp.isSupported()
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val editor = editor(e) ?: return
        PsiDocumentManager.getInstance(project).commitDocument(editor.document)
        val fence = fence(e) ?: return
        val file = fence.containingFile
        val virtualFile = file.virtualFile ?: return
        val fences = PsiTreeUtil.findChildrenOfType(file, MarkdownCodeFence::class.java)
        val number = 1 + fences.count { it.textOffset < fence.textOffset && it.isDiagram() }
        val name = "${virtualFile.nameWithoutExtension}-diagram-$number"
        fence.source()?.let { PngExport.save(project, virtualFile, name, it) }
    }

    private fun editor(e: AnActionEvent) = e.getData(CommonDataKeys.HOST_EDITOR) ?: e.getData(CommonDataKeys.EDITOR)

    private fun fence(e: AnActionEvent): MarkdownCodeFence? {
        val project = e.project ?: return null
        val editor = editor(e) ?: return null
        val file = PsiDocumentManager.getInstance(project).getPsiFile(editor.document) as? MarkdownFile ?: return null
        if (file.textLength == 0) return null
        val element = file.findElementAt(editor.caretModel.offset.coerceAtMost(file.textLength - 1)) ?: return null
        return PsiTreeUtil.getParentOfType(element, MarkdownCodeFence::class.java)?.takeIf { it.isDiagram() }
    }
}
