package com.byteplugins.nocheckout;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.VerticalFlowLayout;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;

import javax.swing.Icon;
import javax.swing.JPanel;
import javax.swing.SwingConstants;

/** What the windows have in common. */
final class Parts {
    private Parts() {
    }

    /** Which way the merge goes, always on top. */
    static JPanel header(MergeFlow flow, String summary) {
        JPanel p = new JPanel(new VerticalFlowLayout(VerticalFlowLayout.TOP, 0, JBUI.scale(4), true, false));
        JBLabel direction = new JBLabel(flow.direction());
        direction.setFont(JBUI.Fonts.label().biggerOn(2).asBold());
        p.add(direction);
        p.add(new JBLabel(summary));
        for (String note : flow.notes) p.add(warning(note));
        return p;
    }

    static JBLabel warning(String text) {
        return label(text, AllIcons.General.Warning);
    }

    static JBLabel error(String text) {
        return label(text, AllIcons.General.Error);
    }

    private static JBLabel label(String text, Icon icon) {
        String shown = text.length() > 1500 ? text.substring(0, 1500) + "..." : text;
        JBLabel l = new JBLabel("<html><body width='" + JBUI.scale(520) + "'>" + MergeFlow.escape(shown).replace("\n", "<br>") + "</body></html>", icon, SwingConstants.LEFT);
        l.setVerticalTextPosition(SwingConstants.TOP);
        return l;
    }

    /** Asks before answers are thrown away. */
    static boolean discard(MergeFlow flow) {
        int n = flow.resolved.size();
        return n == 0 || Messages.showYesNoDialog(flow.project, "Cancel the merge and forget " + (n == 1 ? "the file" : "the " + n + " files") + " you resolved?", MergeFlow.TITLE, "Cancel the Merge", "Keep Working", Messages.getQuestionIcon()) == Messages.YES;
    }
}
