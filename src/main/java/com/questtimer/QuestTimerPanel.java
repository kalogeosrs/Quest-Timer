package com.questtimer;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import javax.inject.Inject;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.Quest;
import net.runelite.api.QuestState;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;
import net.runelite.client.ui.PluginPanel;

public class QuestTimerPanel extends PluginPanel
{
    private final QuestTimerPlugin plugin;
    private final Client client;
    private final ClientThread clientThread;
    private final JPanel content = new JPanel();
    private final JPanel completedRows = new JPanel();
    private final JPanel incompleteRows = new JPanel();
    private final JButton completedToggle = new JButton("− Completed");
    private final JButton incompleteToggle = new JButton("− Incomplete");
    private final JTextField search = new JTextField();
    private final JPanel timerRows = new JPanel();
    private final List<Runnable> timerUpdates = new ArrayList<>();
    private final Timer searchDebounce;
    private boolean completedExpanded = true;
    private boolean incompleteExpanded = true;

    @Inject
    QuestTimerPanel(QuestTimerPlugin plugin, Client client, ClientThread clientThread)
    {
        super(false);
        this.plugin = plugin;
        this.client = client;
        this.clientThread = clientThread;
        this.searchDebounce = new Timer(180, e -> refreshNow());
        this.searchDebounce.setRepeats(false);
        setLayout(new BorderLayout());
        setBackground(ColorScheme.DARK_GRAY_COLOR);

        JPanel header = new JPanel();
        header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
        header.setBackground(ColorScheme.DARK_GRAY_COLOR);
        header.setBorder(BorderFactory.createEmptyBorder(10, 10, 8, 10));

        JLabel title = new JLabel("Quest Timer");
        title.setForeground(Color.WHITE);
        title.setFont(FontManager.getRunescapeBoldFont());
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        header.add(title);
        header.add(Box.createVerticalStrut(8));

        search.setToolTipText("Search quests");
        search.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        search.setAlignmentX(Component.LEFT_ALIGNMENT);
        search.getDocument().addDocumentListener(new DocumentListener()
        {
            @Override public void insertUpdate(DocumentEvent e) { scheduleRefresh(); }
            @Override public void removeUpdate(DocumentEvent e) { scheduleRefresh(); }
            @Override public void changedUpdate(DocumentEvent e) { scheduleRefresh(); }
        });
        header.add(search);
        timerRows.setLayout(new BoxLayout(timerRows, BoxLayout.Y_AXIS));
        timerRows.setBackground(ColorScheme.DARK_GRAY_COLOR);
        timerRows.setAlignmentX(Component.LEFT_ALIGNMENT);
        header.add(timerRows);
        // Keeps the times in the panel ticking
        new Timer(1000, e -> timerUpdates.forEach(Runnable::run)).start();
        add(header, BorderLayout.NORTH);

        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        content.setBackground(ColorScheme.DARK_GRAY_COLOR);
        content.setBorder(BorderFactory.createEmptyBorder(0, 10, 10, 10));

        configureSection(completedToggle, completedRows, true);
        configureSection(incompleteToggle, incompleteRows, false);
        content.add(completedToggle);
        content.add(completedRows);
        content.add(Box.createVerticalStrut(8));
        content.add(incompleteToggle);
        content.add(incompleteRows);

        JScrollPane scrollPane = new JScrollPane(content);
        scrollPane.setBorder(null);
        scrollPane.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        add(scrollPane, BorderLayout.CENTER);
    }

    private void configureSection(JButton toggle, JPanel rows, boolean completed)
    {
        toggle.setHorizontalAlignment(SwingConstants.LEFT);
        toggle.setForeground(Color.WHITE);
        toggle.setBackground(ColorScheme.DARKER_GRAY_COLOR);
        toggle.setFocusPainted(false);
        toggle.setBorder(BorderFactory.createEmptyBorder(7, 5, 7, 5));
        toggle.setAlignmentX(Component.LEFT_ALIGNMENT);
        toggle.addActionListener(e ->
        {
            if (completed)
            {
                completedExpanded = !completedExpanded;
                toggle.setText((completedExpanded ? "−" : "+") + " Completed");
                rows.setVisible(completedExpanded);
            }
            else
            {
                incompleteExpanded = !incompleteExpanded;
                toggle.setText((incompleteExpanded ? "−" : "+") + " Incomplete");
                rows.setVisible(incompleteExpanded);
            }
            revalidate();
            repaint();
        });
        rows.setLayout(new BoxLayout(rows, BoxLayout.Y_AXIS));
        rows.setBackground(ColorScheme.DARK_GRAY_COLOR);
    }

    void refresh()
    {
        searchDebounce.stop();
        refreshNow();
    }

    private void scheduleRefresh()
    {
        searchDebounce.restart();
    }

    private void refreshNow()
    {
        final String query = search.getText() == null ? "" : search.getText().trim().toLowerCase(Locale.ROOT);
        clientThread.invokeLater(() ->
        {
            List<Quest> completed = new ArrayList<>();
            List<Quest> incomplete = new ArrayList<>();
            boolean loggedIn = client.getGameState() == GameState.LOGGED_IN;

            for (Quest quest : Quest.values())
            {
                if (!query.isEmpty() && !quest.getName().toLowerCase(Locale.ROOT).contains(query))
                {
                    continue;
                }
                if (loggedIn && quest.getState(client) == QuestState.FINISHED)
                {
                    completed.add(quest);
                }
                else
                {
                    incomplete.add(quest);
                }
            }

            Comparator<Quest> byName = Comparator.comparing(Quest::getName, String.CASE_INSENSITIVE_ORDER);
            completed.sort(byName);
            incomplete.sort(byName);
            javax.swing.SwingUtilities.invokeLater(() ->
            {
                rebuildRows(completedRows, completed);
                rebuildRows(incompleteRows, incomplete);
                completedToggle.setText((completedExpanded ? "−" : "+") + " Completed (" + completed.size() + ")");
                incompleteToggle.setText((incompleteExpanded ? "−" : "+") + " Incomplete (" + incomplete.size() + ")");
                rebuildTimers();
                completedRows.setVisible(completedExpanded);
                incompleteRows.setVisible(incompleteExpanded);
                revalidate();
                repaint();
            });
        });
    }

    private void rebuildTimers()
    {
        timerRows.removeAll();
        timerUpdates.clear();
        for (Quest quest : plugin.getTimedQuests())
        {
            timerRows.add(Box.createVerticalStrut(8));
            JLabel name = new JLabel(quest.getName());
            name.setForeground(Color.WHITE);
            name.setFont(FontManager.getRunescapeSmallFont());
            name.setAlignmentX(Component.LEFT_ALIGNMENT);
            timerRows.add(name);

            JLabel time = new JLabel();
            time.setForeground(plugin.isPaused(quest) ? Color.YELLOW : Color.WHITE);
            time.setFont(FontManager.getRunescapeBoldFont());
            time.setAlignmentX(Component.LEFT_ALIGNMENT);
            Runnable update = () -> time.setText(QuestTimerOverlay.formatDuration(plugin.getElapsedMillis(quest)));
            update.run();
            timerUpdates.add(update);
            timerRows.add(time);

            JButton button = new JButton(plugin.isPaused(quest) ? "Resume" : "Pause");
            button.setFocusPainted(false);
            button.setAlignmentX(Component.LEFT_ALIGNMENT);
            button.addActionListener(e -> clientThread.invokeLater(() -> plugin.togglePause(quest)));
            timerRows.add(button);
        }
    }

    private void rebuildRows(JPanel target, List<Quest> quests)
    {
        target.removeAll();
        boolean isCompletedSection = target == completedRows;
        for (Quest quest : quests)
        {
            target.add(createQuestRow(quest, isCompletedSection));
        }
        target.revalidate();
        target.repaint();
    }

    private JPanel createQuestRow(Quest quest, boolean isCompleted)
    {
        JPanel row = new JPanel();
        row.setLayout(new BoxLayout(row, BoxLayout.Y_AXIS));
        row.setBackground(ColorScheme.DARK_GRAY_COLOR);
        row.setBorder(BorderFactory.createEmptyBorder(5, 5, 5, 5));
        row.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel name = new JLabel(quest.getName());
        name.setForeground(Color.WHITE);
        name.setFont(FontManager.getRunescapeSmallFont());
        name.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.add(name);

        if (isCompleted)
        {
            Long time = plugin.getPersonalTime(quest);
            JLabel personal = new JLabel(time == null
                ? "Your time: Not recorded"
                : "Your time: " + QuestTimerOverlay.formatDuration(time));
            personal.setForeground(time == null ? Color.LIGHT_GRAY : Color.WHITE);
            personal.setFont(FontManager.getRunescapeSmallFont());
            personal.setAlignmentX(Component.LEFT_ALIGNMENT);
            row.add(personal);
        }

        row.add(new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 2)) {{
            setBackground(ColorScheme.DARK_GRAY_COLOR);
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 1));
            setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, Color.GRAY));
        }});
        return row;
    }
}
