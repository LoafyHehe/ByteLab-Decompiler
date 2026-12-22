package com.example.desktop

import com.example.core.engine.DeviceFileBrowser
import com.example.core.engine.DeviceFileTools
import java.awt.BorderLayout
import java.awt.Desktop
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Image
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.Clip
import javax.swing.BorderFactory
import javax.swing.BoxLayout
import javax.swing.DefaultListModel
import javax.swing.ImageIcon
import javax.swing.JButton
import javax.swing.JCheckBox
import javax.swing.JComboBox
import javax.swing.JDialog
import javax.swing.JFileChooser
import javax.swing.JLabel
import javax.swing.JList
import javax.swing.JOptionPane
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.JTable
import javax.swing.JTextArea
import javax.swing.JTextField
import javax.swing.ListSelectionModel
import javax.swing.SwingUtilities
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener
import javax.swing.table.AbstractTableModel
import javax.swing.table.DefaultTableCellRenderer

class DesktopFileExplorerPanel(
    private val workspacesDir: File,
    private val onDecompileFile: (File) -> Unit,
    private val onStatusMessage: (String) -> Unit
) : JPanel(BorderLayout(10, 10)) {

    enum class CategoryFilter(val label: String) {
        ALL("All Files"),
        BINARIES("APKs, EXEs, DLLs, IPAs"),
        ARCHIVES("Archives / ZIP"),
        IMAGES("Images"),
        AUDIO("Audio"),
        VIDEO("Video"),
        CODE("Code & Config")
    }

    enum class SortBy(val label: String) {
        NAME_ASC("Name (A–Z)"),
        NAME_DESC("Name (Z–A)"),
        SIZE_DESC("Size (Largest)"),
        SIZE_ASC("Size (Smallest)"),
        DATE_DESC("Date (Newest)"),
        DATE_ASC("Date (Oldest)"),
        TYPE("Type")
    }

    private var palette: ThemePalette = DesktopTheme.Light
    private var currentDir: File = resolveInitialDirectory()
    private var allRawEntries: List<File> = emptyList()
    private var filteredEntries: List<File> = emptyList()
    private var activeClip: Clip? = null

    private val placesModel = DefaultListModel<PlaceItem>()
    private val placesList = JList(placesModel)
    private val pathField = JTextField()
    private val searchField = JTextField()
    private val categoryCombo = JComboBox(CategoryFilter.entries.toTypedArray())
    private val sortCombo = JComboBox(SortBy.entries.toTypedArray())
    private val showHiddenBox = JCheckBox("Hidden", false)

    private val upButton = JButton("Up")
    private val refreshButton = JButton("Refresh")
    private val chooseFolderButton = JButton("Open Folder…")
    private val decompileSelectedButton = JButton("Decompile Selected")
    private val previewSelectedButton = JButton("Preview / Play")
    private val statusLabel = JLabel("Ready")

    private val tableModel = FileTableModel()
    private val table = JTable(tableModel)
    private val sidebarPanel = JPanel(BorderLayout(6, 6))
    private val toolbarPanel = JPanel(BorderLayout(8, 8))
    private val filterPanel = JPanel(FlowLayout(FlowLayout.LEFT, 8, 4))
    private val footerPanel = JPanel(BorderLayout(8, 8))

    private data class PlaceItem(val label: String, val dir: File) {
        override fun toString(): String = label
    }

    init {
        border = BorderFactory.createEmptyBorder(10, 10, 10, 10)
        buildLayout()
        wireEvents()
        refreshPlaces()
        loadDirectory(currentDir)
        applyTheme(DesktopTheme.Light)
    }

    private fun resolveInitialDirectory(): File {
        val home = File(System.getProperty("user.home", "."))
        val downloads = File(home, "Downloads")
        if (downloads.exists() && downloads.isDirectory && downloads.canRead()) return downloads
        if (home.exists() && home.isDirectory && home.canRead()) return home
        return File(".").canonicalFile
    }

    private fun buildLayout() {
        // Left places & drives panel
        val placesTitle = JLabel("DRIVES & PLACES")
        placesTitle.font = DesktopTheme.uiFont(11, java.awt.Font.BOLD)
        placesList.selectionMode = ListSelectionModel.SINGLE_SELECTION
        placesList.font = DesktopTheme.uiFont(13)
        placesList.fixedCellHeight = 32
        DesktopTheme.makeClickable(placesList)

        sidebarPanel.preferredSize = Dimension(215, 400)
        sidebarPanel.add(placesTitle, BorderLayout.NORTH)
        sidebarPanel.add(JScrollPane(placesList), BorderLayout.CENTER)

        // Top toolbar (Up, Path, Go, Choose Folder)
        val navButtons = JPanel(FlowLayout(FlowLayout.LEFT, 6, 0))
        navButtons.isOpaque = false
        navButtons.add(upButton)
        navButtons.add(refreshButton)
        navButtons.add(chooseFolderButton)

        pathField.font = DesktopTheme.monoFont(12)
        toolbarPanel.add(navButtons, BorderLayout.WEST)
        toolbarPanel.add(pathField, BorderLayout.CENTER)

        searchField.preferredSize = Dimension(200, 28)
        searchField.toolTipText = "Search current folder"
        filterPanel.add(JLabel("Filter:"))
        filterPanel.add(categoryCombo)
        filterPanel.add(JLabel("Sort:"))
        filterPanel.add(sortCombo)
        filterPanel.add(JLabel("Search:"))
        filterPanel.add(searchField)
        filterPanel.add(showHiddenBox)

        val topStack = JPanel()
        topStack.layout = BoxLayout(topStack, BoxLayout.Y_AXIS)
        topStack.isOpaque = false
        topStack.add(toolbarPanel)
        topStack.add(filterPanel)

        // Center table
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION)
        table.rowHeight = 30
        table.showHorizontalLines = true
        table.showVerticalLines = false
        table.font = DesktopTheme.uiFont(13)
        table.tableHeader.font = DesktopTheme.uiFont(12, java.awt.Font.BOLD)
        table.autoCreateRowSorter = false
        table.columnModel.getColumn(0).preferredWidth = 68
        table.columnModel.getColumn(0).maxWidth = 84
        table.columnModel.getColumn(1).preferredWidth = 360
        table.columnModel.getColumn(2).preferredWidth = 100
        table.columnModel.getColumn(3).preferredWidth = 150

        // Right-click or action footer
        val actionBar = JPanel(FlowLayout(FlowLayout.RIGHT, 8, 0))
        actionBar.isOpaque = false
        actionBar.add(previewSelectedButton)
        actionBar.add(decompileSelectedButton)
        footerPanel.add(statusLabel, BorderLayout.WEST)
        footerPanel.add(actionBar, BorderLayout.EAST)

        val centerPanel = JPanel(BorderLayout(8, 8))
        centerPanel.isOpaque = false
        centerPanel.add(topStack, BorderLayout.NORTH)
        centerPanel.add(JScrollPane(table), BorderLayout.CENTER)
        centerPanel.add(footerPanel, BorderLayout.SOUTH)

        add(sidebarPanel, BorderLayout.WEST)
        add(centerPanel, BorderLayout.CENTER)
    }

    private fun wireEvents() {
        upButton.addActionListener {
            currentDir.parentFile?.let { loadDirectory(it) }
        }
        refreshButton.addActionListener {
            refreshPlaces()
            loadDirectory(currentDir)
        }
        chooseFolderButton.addActionListener {
            val chooser = JFileChooser(currentDir).apply {
                fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
                dialogTitle = "Browse Folder in ByteLab"
            }
            if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
                chooser.selectedFile?.let { loadDirectory(it) }
            }
        }
        pathField.addActionListener {
            val target = File(pathField.text.trim())
            if (target.exists() && target.isDirectory) {
                loadDirectory(target)
            } else if (target.exists() && target.isFile) {
                handleOpenFile(target)
            } else {
                onStatusMessage("Folder not found: ${pathField.text}")
            }
        }
        placesList.addListSelectionListener { e ->
            if (!e.valueIsAdjusting) {
                placesList.selectedValue?.let { item ->
                    if (item.dir.exists()) loadDirectory(item.dir)
                }
            }
        }
        categoryCombo.addActionListener { applyFilterAndSort() }
        sortCombo.addActionListener { applyFilterAndSort() }
        showHiddenBox.addActionListener { loadDirectory(currentDir) }

        searchField.document.addDocumentListener(object : DocumentListener {
            override fun insertUpdate(e: DocumentEvent?) = applyFilterAndSort()
            override fun removeUpdate(e: DocumentEvent?) = applyFilterAndSort()
            override fun changedUpdate(e: DocumentEvent?) = applyFilterAndSort()
        })

        table.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                if (e.clickCount == 2) {
                    val row = table.selectedRow
                    if (row in filteredEntries.indices) {
                        handleOpenFile(filteredEntries[row])
                    }
                }
            }
        })

        decompileSelectedButton.addActionListener {
            val row = table.selectedRow
            if (row !in filteredEntries.indices) {
                onStatusMessage("Select a file to decompile.")
                return@addActionListener
            }
            val file = filteredEntries[row]
            if (file.isDirectory) {
                loadDirectory(file)
            } else {
                onDecompileFile(file)
            }
        }

        previewSelectedButton.addActionListener {
            val row = table.selectedRow
            if (row !in filteredEntries.indices) {
                onStatusMessage("Select a file to preview.")
                return@addActionListener
            }
            val file = filteredEntries[row]
            if (file.isDirectory) {
                loadDirectory(file)
            } else {
                openQuickPreview(file)
            }
        }
    }

    fun refreshPlaces() {
        placesModel.clear()
        val userHome = File(System.getProperty("user.home", "."))
        val candidates = listOf(
            "Home" to userHome,
            "Downloads" to File(userHome, "Downloads"),
            "Desktop" to File(userHome, "Desktop"),
            "Documents" to File(userHome, "Documents"),
            "ByteLab Workspaces" to workspacesDir
        )
        candidates.forEach { (label, dir) ->
            if (dir.exists() && dir.isDirectory) {
                placesModel.addElement(PlaceItem(label, dir))
            }
        }
        File.listRoots()?.forEach { root ->
            val label = "Drive ${root.absolutePath}"
            placesModel.addElement(PlaceItem(label, root))
        }
    }

    fun loadDirectory(dir: File) {
        currentDir = dir
        pathField.text = dir.absolutePath
        upButton.isEnabled = dir.parentFile != null
        val showHidden = showHiddenBox.isSelected
        val raw = runCatching { dir.listFiles()?.toList().orEmpty() }.getOrDefault(emptyList())
        allRawEntries = raw.filter { f ->
            showHidden || !f.name.startsWith(".")
        }
        applyFilterAndSort()
    }

    private fun applyFilterAndSort() {
        val filter = (categoryCombo.selectedItem as? CategoryFilter) ?: CategoryFilter.ALL
        val sort = (sortCombo.selectedItem as? SortBy) ?: SortBy.NAME_ASC
        val query = searchField.text.trim()

        val filtered = allRawEntries.filter { f ->
            if (query.isNotEmpty() && !f.name.contains(query, ignoreCase = true)) return@filter false
            if (f.isDirectory) return@filter true
            val ext = f.extension.lowercase(Locale.US)
            when (filter) {
                CategoryFilter.ALL -> true
                CategoryFilter.BINARIES -> ext in DeviceFileBrowser.APK_EXTS ||
                    ext in DeviceFileBrowser.DOTNET_EXTS ||
                    ext in DeviceFileBrowser.IOS_EXTS ||
                    ext == "jar" || ext == "class" || ext == "so" || ext == "elf"
                CategoryFilter.ARCHIVES -> ext in DeviceFileBrowser.ARCHIVE_CONTAINER_EXTS
                CategoryFilter.IMAGES -> ext in DeviceFileBrowser.IMAGE_EXTS
                CategoryFilter.AUDIO -> ext in DeviceFileBrowser.AUDIO_EXTS
                CategoryFilter.VIDEO -> ext in DeviceFileBrowser.VIDEO_EXTS
                CategoryFilter.CODE -> ext in DeviceFileBrowser.CODE_EXTS || ext in DeviceFileBrowser.DOC_EXTS
            }
        }

        val comparator: Comparator<File> = when (sort) {
            SortBy.NAME_ASC -> compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase(Locale.US) }
            SortBy.NAME_DESC -> compareBy<File> { !it.isDirectory }.thenByDescending { it.name.lowercase(Locale.US) }
            SortBy.SIZE_DESC -> compareBy<File> { !it.isDirectory }.thenByDescending { it.length() }
            SortBy.SIZE_ASC -> compareBy<File> { !it.isDirectory }.thenBy { it.length() }
            SortBy.DATE_DESC -> compareBy<File> { !it.isDirectory }.thenByDescending { it.lastModified() }
            SortBy.DATE_ASC -> compareBy<File> { !it.isDirectory }.thenBy { it.lastModified() }
            SortBy.TYPE -> compareBy<File> { !it.isDirectory }.thenBy { it.extension.lowercase(Locale.US) }
                .thenBy { it.name.lowercase(Locale.US) }
        }

        filteredEntries = filtered.sortedWith(comparator)
        tableModel.setItems(filteredEntries)
        val folderCount = filteredEntries.count { it.isDirectory }
        val fileCount = filteredEntries.size - folderCount
        statusLabel.text = "$folderCount folders, $fileCount files in ${currentDir.name.ifBlank { currentDir.absolutePath }}"
    }

    private fun handleOpenFile(file: File) {
        if (file.isDirectory) {
            loadDirectory(file)
            return
        }
        when {
            DeviceFileTools.isImageFile(file.name) -> openImagePreview(file)
            DeviceFileTools.isAudioFile(file.name) -> playOrOpenAudio(file)
            DeviceFileTools.isVideoFile(file.name) -> openWithSystemOrMessage(file)
            DeviceFileBrowser.isInspectableBinary(file.name) -> onDecompileFile(file)
            else -> openQuickPreview(file)
        }
    }

    private fun openQuickPreview(file: File) {
        when {
            DeviceFileTools.isImageFile(file.name) -> openImagePreview(file)
            DeviceFileTools.isAudioFile(file.name) -> playOrOpenAudio(file)
            file.length() <= 512L * 1024L && isLikelyText(file) -> showTextDialog(file)
            else -> onDecompileFile(file)
        }
    }

    private fun isLikelyText(file: File): Boolean {
        val sample = runCatching {
            file.inputStream().use { inp ->
                val b = ByteArray(1024)
                val n = inp.read(b).coerceAtLeast(0)
                b.copyOf(n)
            }
        }.getOrDefault(ByteArray(0))
        if (sample.isEmpty()) return true
        return sample.none { it.toInt() == 0 }
    }

    private fun openImagePreview(file: File) {
        val img = runCatching { ImageIO.read(file) }.getOrNull()
        if (img == null) {
            openWithSystemOrMessage(file)
            return
        }
        val maxW = 780
        val maxH = 540
        val scale = minOf(maxW.toDouble() / img.width.coerceAtLeast(1), maxH.toDouble() / img.height.coerceAtLeast(1), 1.0)
        val scaled = if (scale < 1.0) {
            img.getScaledInstance((img.width * scale).toInt().coerceAtLeast(1), (img.height * scale).toInt().coerceAtLeast(1), Image.SCALE_SMOOTH)
        } else img

        val dialog = JDialog(SwingUtilities.getWindowAncestor(this), "${file.name} (${img.width}×${img.height})")
        dialog.contentPane.background = palette.surfaceBg
        val imgLabel = JLabel(ImageIcon(scaled))
        imgLabel.border = BorderFactory.createEmptyBorder(12, 12, 12, 12)
        dialog.add(JScrollPane(imgLabel))
        dialog.pack()
        dialog.setLocationRelativeTo(this)
        dialog.isVisible = true
    }

    private fun playOrOpenAudio(file: File) {
        val ext = file.extension.lowercase(Locale.US)
        if (ext == "wav" || ext == "au" || ext == "aiff") {
            runCatching {
                activeClip?.stop()
                activeClip?.close()
                val stream = AudioSystem.getAudioInputStream(file)
                val clip = AudioSystem.getClip()
                clip.open(stream)
                clip.start()
                activeClip = clip
                onStatusMessage("Playing ${file.name}…")
                return
            }
        }
        openWithSystemOrMessage(file)
    }

    private fun openWithSystemOrMessage(file: File) {
        val launched = runCatching {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                Desktop.getDesktop().open(file)
                true
            } else false
        }.getOrDefault(false)
        if (launched) {
            onStatusMessage("Opened ${file.name} in system handler.")
        } else {
            JOptionPane.showMessageDialog(
                this,
                "Preview/playback is handled by your OS player for .${file.extension}. File path:\n${file.absolutePath}",
                file.name,
                JOptionPane.INFORMATION_MESSAGE
            )
        }
    }

    private fun showTextDialog(file: File) {
        val text = runCatching { file.readText(Charsets.UTF_8) }.getOrElse { "// Failed to read file: ${it.message}" }
        val area = JTextArea(text).apply {
            isEditable = false
            font = DesktopTheme.monoFont(13)
            background = palette.codeBg
            foreground = palette.textPrimary
            caretPosition = 0
        }
        val dialog = JDialog(SwingUtilities.getWindowAncestor(this), file.name)
        dialog.setSize(820, 560)
        dialog.add(JScrollPane(area))
        dialog.setLocationRelativeTo(this)
        dialog.isVisible = true
    }

    fun applyTheme(newPalette: ThemePalette) {
        palette = newPalette
        background = palette.windowBg
        DesktopTheme.applyBorderAndBg(sidebarPanel, palette.sidebarBg, DesktopTheme.cardBorder(palette, 10))
        toolbarPanel.isOpaque = false
        filterPanel.isOpaque = false
        footerPanel.isOpaque = false

        placesList.background = palette.sidebarBg
        placesList.foreground = palette.textPrimary
        placesList.selectionBackground = palette.selectionBg
        placesList.selectionForeground = palette.textPrimary

        pathField.background = palette.surfaceBg
        pathField.foreground = palette.textPrimary
        pathField.caretColor = palette.textPrimary
        pathField.border = DesktopTheme.cardBorder(palette, 5)

        searchField.background = palette.surfaceBg
        searchField.foreground = palette.textPrimary
        searchField.caretColor = palette.textPrimary
        searchField.border = DesktopTheme.cardBorder(palette, 5)

        table.background = palette.surfaceBg
        table.foreground = palette.textPrimary
        table.selectionBackground = palette.selectionBg
        table.selectionForeground = palette.textPrimary
        table.gridColor = palette.borderColor
        table.tableHeader.background = palette.elevatedBg
        table.tableHeader.foreground = palette.textSecondary

        statusLabel.foreground = palette.textMuted
        showHiddenBox.isOpaque = false
        showHiddenBox.foreground = palette.textSecondary

        DesktopTheme.styleSecondaryButton(upButton, palette)
        DesktopTheme.styleSecondaryButton(refreshButton, palette)
        DesktopTheme.styleSecondaryButton(chooseFolderButton, palette)
        DesktopTheme.styleSecondaryButton(previewSelectedButton, palette)
        DesktopTheme.stylePrimaryButton(decompileSelectedButton, palette)

        table.setDefaultRenderer(Any::class.java, object : DefaultTableCellRenderer() {
            override fun getTableCellRendererComponent(
                tbl: JTable,
                value: Any?,
                isSelected: Boolean,
                hasFocus: Boolean,
                row: Int,
                column: Int
            ): java.awt.Component {
                val c = super.getTableCellRendererComponent(tbl, value, isSelected, hasFocus, row, column)
                background = if (isSelected) palette.selectionBg else palette.surfaceBg
                foreground = if (column == 0) palette.accent else palette.textPrimary
                font = if (column == 0) DesktopTheme.uiFont(11, java.awt.Font.BOLD) else DesktopTheme.uiFont(13)
                border = BorderFactory.createEmptyBorder(0, 8, 0, 8)
                return c
            }
        })
        repaint()
    }

    private class FileTableModel : AbstractTableModel() {
        private var items: List<File> = emptyList()
        private val columns = arrayOf("Type", "Name", "Size", "Modified")

        fun setItems(newItems: List<File>) {
            items = newItems
            fireTableDataChanged()
        }

        override fun getRowCount(): Int = items.size
        override fun getColumnCount(): Int = columns.size
        override fun getColumnName(column: Int): String = columns[column]

        override fun getValueAt(rowIndex: Int, columnIndex: Int): Any {
            val f = items[rowIndex]
            return when (columnIndex) {
                0 -> if (f.isDirectory) "DIR" else (DeviceFileBrowser.categoryBadgeFor(f.name) ?: f.extension.uppercase(Locale.US).ifBlank { "FILE" })
                1 -> f.name
                2 -> if (f.isDirectory) "<DIR>" else DesktopTheme.formatBytes(f.length())
                3 -> DesktopTheme.formatTimestamp(f.lastModified())
                else -> ""
            }
        }
    }
}
