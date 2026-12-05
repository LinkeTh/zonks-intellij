package dev.zonks.intellij

import com.intellij.ide.ui.LafManager
import com.intellij.ide.ui.LafManagerListener
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.service
import com.intellij.openapi.options.Configurable
import com.intellij.openapi.options.ConfigurationException
import com.intellij.openapi.ui.ComboBox
import com.intellij.ui.JBColor
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBTextField
import com.intellij.util.messages.Topic
import com.intellij.util.ui.FormBuilder
import com.intellij.util.ui.UIUtil
import java.awt.Color
import javax.swing.JComponent

private const val AUTO = "Follow IDE"
private val themes = listOf("zonks", "zonks-dark", "yeti", "yeti-dark", "nord", "nord-dark",
    "dracula", "dracula-dark", "tokyo-night", "tokyo-night-dark", "catppuccin", "catppuccin-dark", "hornet", "hornet-dark",
    "base", "default", "dark", "forest", "neutral", "neo", "neo-dark",
    "redux", "redux-dark", "redux-color", "redux-dark-color")

internal fun interface PreviewSettingsListener {
    fun refresh()

    companion object {
        val TOPIC = Topic.create("Zonks preview settings", PreviewSettingsListener::class.java)
        fun publish() = ApplicationManager.getApplication().messageBus.syncPublisher(TOPIC).refresh()
    }
}

internal class ZonksAppearanceListener : LafManagerListener {
    override fun lookAndFeelChanged(source: LafManager) = PreviewSettingsListener.publish()
}

internal data class RenderOptions(
    val theme: String, val look: String, val background: String?, val width: Int?,
    val timeoutSeconds: Int, val liftLimits: Boolean,
) {
    val sourceLimit get() = if (liftLimits) 1024 * 1024 else 256_000

    fun accepts(source: String) = source.length <= sourceLimit && source.toByteArray(Charsets.UTF_8).size <= sourceLimit
}

internal data class PreviewColors(val surface: String, val text: String, val hint: String, val error: String) {
    companion object {
        fun current() = PreviewColors(
            UIUtil.getPanelBackground().css(), UIUtil.getLabelForeground().css(),
            UIUtil.getContextHelpForeground().css(), JBColor.namedColor("Label.errorForeground", JBColor.RED).css(),
        )

        private fun Color.css() = "#%06x".format(rgb and 0xffffff)
    }
}

@Service(Service.Level.APP)
@State(name = "ZonksSettings", storages = [Storage("zonks.xml")])
class ZonksSettings : PersistentStateComponent<ZonksSettings.Data> {
    data class Data(
        var theme: String = AUTO,
        var handDrawn: Boolean = false,
        var background: String = "",
        var layoutWidth: Int = 0,
        var timeoutSeconds: Int = 5,
        var liftLimits: Boolean = true,
    ) {
        internal fun options(dark: Boolean) = RenderOptions(
            theme = theme.takeIf { it in themes } ?: if (dark) "zonks-dark" else "zonks",
            look = if (handDrawn) "handDrawn" else "classic",
            background = background.ifEmpty { null },
            width = layoutWidth.takeIf { it in 1..100_000 },
            timeoutSeconds = timeoutSeconds.takeIf { it > 0 } ?: 5,
            liftLimits = liftLimits,
        )
    }

    @Volatile private var data = Data()
    override fun getState() = data
    override fun loadState(state: Data) { data = state }

    internal fun options() = data.options(!JBColor.isBright())

    companion object {
        fun getInstance(): ZonksSettings = service()
    }
}

/** Settings | Tools | Zonks. */
class ZonksConfigurable : Configurable {
    private val theme = ComboBox((listOf(AUTO) + themes).toTypedArray())
    private val look = ComboBox(arrayOf("Classic", "Hand-drawn"))
    private val background = JBTextField().apply { emptyText.text = "Automatic, or #RRGGBB" }
    private val width = JBTextField().apply { emptyText.text = "Engine default" }
    private val timeout = JBTextField()
    private val limits = JBCheckBox("Lift Mermaid text and edge limits (up to 1 MiB of source)")

    override fun getDisplayName() = "Zonks"

    override fun createComponent(): JComponent {
        reset()
        return FormBuilder.createFormBuilder()
            .addLabeledComponent("Diagram theme", theme)
            .addLabeledComponent("Diagram look", look)
            .addLabeledComponent("Diagram background", background)
            .addLabeledComponent("Gantt and C4 layout width (px)", width)
            .addLabeledComponent("Render timeout (seconds)", timeout)
            .addComponent(limits)
            .addComponentFillVertically(javax.swing.JPanel(), 0)
            .panel
    }

    private fun readForm(): ZonksSettings.Data {
        val color = background.text.trim()
        if (color.isNotEmpty() && !Regex("#[0-9a-fA-F]{6}").matches(color))
            throw ConfigurationException("Enter a background color as #RRGGBB or leave it blank.")
        val pixels = if (width.text.isBlank()) 0 else width.text.trim().toIntOrNull()?.takeIf { it in 1..100_000 }
            ?: throw ConfigurationException("Enter a layout width between 1 and 100,000 pixels.")
        val seconds = timeout.text.trim().toIntOrNull()?.takeIf { it > 0 }
            ?: throw ConfigurationException("Enter a positive whole number of seconds.")
        return ZonksSettings.Data(theme.selectedItem as String, look.selectedIndex == 1,
            color, pixels, seconds, limits.isSelected)
    }

    override fun isModified() = try {
        readForm() != ZonksSettings.getInstance().state
    } catch (_: ConfigurationException) { true }

    override fun apply() {
        ZonksSettings.getInstance().loadState(readForm())
        PreviewSettingsListener.publish()
    }

    override fun reset() {
        val state = ZonksSettings.getInstance().state
        theme.selectedItem = state.theme.takeIf { it in themes } ?: AUTO
        look.selectedIndex = if (state.handDrawn) 1 else 0
        background.text = state.background
        width.text = state.layoutWidth.takeIf { it != 0 }?.toString().orEmpty()
        timeout.text = state.timeoutSeconds.toString()
        limits.isSelected = state.liftLimits
    }
}
