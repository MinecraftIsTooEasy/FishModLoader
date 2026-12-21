package net.xiaoyu233.fml.config.editor;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import net.xiaoyu233.fml.config.*;

import javax.swing.*;
import javax.swing.tree.*;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.util.EventObject;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

public class ConfigEditor extends JFrame {
    // Keep Swing initialization off the startup path, especially on dedicated servers.
    static {
        if (System.getProperty("os.name", "").startsWith("Windows")) {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (ReflectiveOperationException | UnsupportedLookAndFeelException e) {
                net.xiaoyu233.fml.FishLoader.LOGGER.debug("Using default editor theme", e);
            }
        }
    }

    private static final Font TREE_FONT = new Font("Default", Font.PLAIN,16);
    private final Map<ConfigRegistry, List<ConfigTreeNode>> nodes = new LinkedHashMap<>();
    private final int width = 600,height = 550;
    public ConfigEditor(List<ConfigRegistry> registries) {
        DefaultMutableTreeNode root = new DefaultMutableTreeNode("所有配置");
        for (ConfigRegistry registry : registries) {
            DefaultMutableTreeNode defaultMutableTreeNode = new DefaultMutableTreeNode("配置文件 " + registry.getPathToConfigFile().getName());
            root.add(defaultMutableTreeNode);
            this.addAllConfigs(registry.getRoot(),defaultMutableTreeNode);
            nodes.put(registry, java.util.Collections.list(defaultMutableTreeNode.depthFirstEnumeration()).stream()
                    .filter(ConfigTreeNode.class::isInstance).map(ConfigTreeNode.class::cast).toList());
        }
        TreeModel model = new DefaultTreeModel(root);
        JTree tree = new JTree(model);
        tree.setFont(TREE_FONT);
        tree.setExpandsSelectedPaths(true);
        tree.setRowHeight(TREE_FONT.getSize() + 5);
        tree.setCellRenderer(new DefaultTreeCellRenderer(){
            @Override
            public Component getTreeCellRendererComponent(JTree tree, Object value, boolean sel, boolean expanded, boolean leaf, int row, boolean hasFocus) {
                if (!(value instanceof ConfigTreeNode)){
                    return super.getTreeCellRendererComponent(tree, value, sel, expanded, leaf, row, hasFocus);
                }else {
                    EditingUnit editingUnit = ((ConfigTreeNode) value).editingUnit;
                    editingUnit.setBackground(hasFocus ? this.getBackgroundSelectionColor() : this.getBackgroundNonSelectionColor());
                    return editingUnit;
                }
            }
        });
        JScrollPane scrollPane = new JScrollPane(tree);
        this.setLayout(new BorderLayout());
        this.add(scrollPane, BorderLayout.CENTER);
        this.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        Box optBox = Box.createHorizontalBox();
        JButton cancel = new JButton("取消");
        cancel.addActionListener(e -> ConfigEditor.this.dispose());
        optBox.add(cancel);
        optBox.add(Box.createVerticalGlue());
        JButton reset = new JButton("重置当前选项");
        reset.addActionListener(e -> {
            Object lastSelectedPathComponent = tree.getLastSelectedPathComponent();
            if (lastSelectedPathComponent instanceof ConfigTreeNode){
                ConfigTreeNode node = (ConfigTreeNode) lastSelectedPathComponent;
                node.editingUnit.reset.run();
                node.editingUnit.repaint();
                tree.repaint();
            }
        });
        optBox.add(reset);
        optBox.add(Box.createHorizontalGlue());
        JButton save = new JButton("保存并退出");
        save.addActionListener(e -> {
            if (tree.isEditing() && !tree.stopEditing()) return;
            boolean restart = false;
            Map<ConfigRegistry, Map<ConfigEntry<?>, JsonElement>> pending = new LinkedHashMap<>();
            for (ConfigRegistry registry : registries) {
                try {
                    Map<ConfigEntry<?>, JsonElement> edits = new LinkedHashMap<>();
                    for (ConfigTreeNode node : nodes.get(registry)) {
                        EditingUnit unit = node.editingUnit;
                        JsonElement value = unit.read.get();
                        if (!value.toString().equals(unit.initial.toString())) edits.put(node.getConfigEntry(), value);
                    }
                    if (!edits.isEmpty()) pending.put(registry, edits);
                } catch (RuntimeException ex) {
                    JOptionPane.showMessageDialog(this, "输入无效 " + registry.getPathToConfigFile() + "\n" + ex.getMessage(),
                            "保存失败", JOptionPane.ERROR_MESSAGE);
                    return;
                }
            }
            for (var registry : pending.keySet()) {
                try {
                    restart |= registry.saveEdits(pending.get(registry)).restartRequired();
                    for (var node : nodes.get(registry)) {
                        node.editingUnit.initial = node.editingUnit.read.get();
                    }
                } catch (IOException | RuntimeException ex) {
                    JOptionPane.showMessageDialog(this, "无法保存 " + registry.getPathToConfigFile() + "\n" + ex.getMessage(),
                            "保存失败", JOptionPane.ERROR_MESSAGE);
                    return;
                }
            }
            JOptionPane.showMessageDialog(this, restart ? "保存成功，部分更改将在重启后生效" : "保存成功");
            ConfigEditor.this.dispose();
        });
        optBox.add(save);
        this.add(optBox,BorderLayout.SOUTH);
        tree.setEditable(true);
        tree.setCellEditor(new DefaultCellEditor(new JTextField()){

            @Override
            public Component getTreeCellEditorComponent(JTree tree, Object value, boolean isSelected, boolean expanded, boolean leaf, int row) {
                if (!(value instanceof ConfigTreeNode)){
                    if (!expanded){
                        tree.expandPath(tree.getSelectionPath());
                    }else {
                        tree.collapsePath(tree.getSelectionPath());
                    }
                }
                return tree.getCellRenderer().getTreeCellRendererComponent(tree,value,isSelected,expanded,leaf,row,true);
            }

            //Make can expand/collapse by double click
            @Override
            public boolean isCellEditable(EventObject anEvent) {
                if (anEvent instanceof MouseEvent) {
                    TreePath path = tree.getPathForLocation(
                            ((MouseEvent)anEvent).getX(),
                            ((MouseEvent)anEvent).getY());
                    if (path!=null) {
                        Object value = path.getLastPathComponent();
                        if (!(value instanceof ConfigTreeNode)){
                            if ( ((MouseEvent) anEvent).getClickCount() >= 1) {
                                if (tree.isExpanded(path)) {
                                    tree.collapsePath(path);
                                } else {
                                    tree.expandPath(path);
                                }
                            }
                            return false;
                        }else {
                            return true;
                        }
                    }
                }
                return true;
            }

        });
        DisplayMode displayMode = this.getGraphicsConfiguration().getDevice().getDisplayMode();
        this.setBounds((displayMode.getWidth() - this.width) / 2,(displayMode.getHeight() - this.height) / 2,this.width,this.height);
    }

    private void addAllConfigs(Config config, DefaultMutableTreeNode root){
        if (config instanceof ConfigCategory){
            String comment = ((ConfigCategory) config).getComment();
            if (comment == null || comment.isEmpty()){
                comment = config.getName();
            }
            DefaultMutableTreeNode defaultMutableTreeNode = new DefaultMutableTreeNode(comment);
            root.add(defaultMutableTreeNode);
            for (Config child : ((ConfigCategory) config).getChild()) {
                addAllConfigs(child,defaultMutableTreeNode);
            }
        } else if (config instanceof ConfigEntry){
            root.add(new ConfigTreeNode((ConfigEntry<?>) config));
        }
    }

    static class ConfigTreeNode extends DefaultMutableTreeNode{
        private final ConfigEntry<?> configEntry;
        private final EditingUnit editingUnit;

        ConfigTreeNode(ConfigEntry<?> configEntry) {
            this.configEntry = configEntry;
            editingUnit = new EditingUnit(this);
        }

        public ConfigEntry<?> getConfigEntry() {
            return configEntry;
        }

        @Override
        public String toString() {
            return configEntry.getComment() == null ? configEntry.getName() : configEntry.getComment();
        }
    }



    static class EditingUnit extends Box{
        private JsonElement initial;
        private final Supplier<JsonElement> read;
        private final Runnable reset;

        private EditingUnit(ConfigTreeNode node) {
            super(BoxLayout.X_AXIS);
            ConfigEntry<?> entry = node.getConfigEntry();
            JLabel label = new JLabel(node + (entry.requiresRestart() ? "（重启生效）" : ""));
            label.setFont(TREE_FONT);
            add(label);
            add(Box.createHorizontalGlue());
            initial = unwrap(entry.write());
            JsonElement fallback = unwrap(entry.writeDefault());
            JComponent input;
            if (initial.isJsonPrimitive() && initial.getAsJsonPrimitive().isBoolean()) {
                JCheckBox box = new JCheckBox();
                box.setSelected(initial.getAsBoolean());
                read = () -> new JsonPrimitive(box.isSelected());
                reset = () -> box.setSelected(fallback.getAsBoolean());
                input = box;
            } else {
                boolean string = initial.isJsonPrimitive() && initial.getAsJsonPrimitive().isString();
                JTextField field = new JTextField(string ? initial.getAsString() : initial.toString(), 16);
                read = () -> string ? new JsonPrimitive(field.getText()) : JsonParser.parseString(field.getText());
                reset = () -> field.setText(string ? fallback.getAsString() : fallback.toString());
                input = field;
            }
            input.setFont(TREE_FONT);
            add(input);
        }

        private static JsonElement unwrap(JsonElement json) {
            return json.isJsonObject() ? json.getAsJsonObject().get("value") : json;
        }

        @Override
        public void paint(Graphics g) {
            if (this.getBackground() != null ) {
                g.setColor(this.getBackground());
                g.fillRect(0, 0, getWidth(), getHeight());
            }
            super.paint(g);
        }
    }
}
