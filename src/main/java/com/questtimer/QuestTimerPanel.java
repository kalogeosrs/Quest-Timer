package com.questtimer;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import javax.inject.Inject;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.Quest;
import net.runelite.api.QuestState;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;
import net.runelite.client.ui.PluginPanel;

public class QuestTimerPanel extends PluginPanel
{
    private static final int MIN_RANKED_FOR_OVERALL = 5;
    private static final String ONLY_TIMED_KEY = "onlyTimed";

    // O outline, C cup colour, L highlight, S shadow
    private static final String[] TROPHY = {
        "..OOOOOOOO..",
        "OOOLLCCCSOOO",
        "O.OLCCCCSO.O",
        "O.OLCCCCSO.O",
        "OOOLCCCCSOOO",
        "..OOCCCSOO..",
        "...OOCSOO...",
        "....OCSO....",
        "...OOCSOO...",
        "..OLCCCCSO..",
        "..OSSSSSSO..",
        "..OOOOOOOO.."
    };

    private final QuestTimerPlugin plugin;
    private final Client client;
    private final ClientThread clientThread;
    private final ConfigManager configManager;
    private final QuestTimerConfig config;
    private final JPanel top = column();
    private final JPanel completedRows = column();
    private final JPanel incompleteRows = column();
    private final JButton completedToggle = new JButton();
    private final JButton incompleteToggle = new JButton();
    private final JTextField search = new JTextField();
    private final JCheckBox onlyTimed = new JCheckBox("Only show timed quests");
    private final List<Runnable> timerUpdates = new ArrayList<>();
    private final Set<Quest> expanded = EnumSet.noneOf(Quest.class);
    private final Timer searchDebounce;
    private boolean completedExpanded = true;
    private boolean incompleteExpanded = false;

    @Inject
    QuestTimerPanel(QuestTimerPlugin plugin, Client client, ClientThread clientThread, ConfigManager configManager,
        QuestTimerConfig config)
    {
        super(false);
        this.plugin = plugin;
        this.client = client;
        this.clientThread = clientThread;
        this.configManager = configManager;
        this.config = config;
        searchDebounce = new Timer(180, e -> refreshNow());
        searchDebounce.setRepeats(false);
        setLayout(new BorderLayout());
        setBackground(ColorScheme.DARK_GRAY_COLOR);

        JPanel header = column();
        header.setBorder(BorderFactory.createEmptyBorder(10, 10, 6, 10));
        header.add(top);

        search.setToolTipText("Search all quests");
        search.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        search.setAlignmentX(Component.LEFT_ALIGNMENT);
        search.getDocument().addDocumentListener(new DocumentListener()
        {
            @Override public void insertUpdate(DocumentEvent e) { searchDebounce.restart(); }
            @Override public void removeUpdate(DocumentEvent e) { searchDebounce.restart(); }
            @Override public void changedUpdate(DocumentEvent e) { searchDebounce.restart(); }
        });
        header.add(search);

        onlyTimed.setSelected(!"false".equals(
            configManager.getConfiguration(QuestTimerPlugin.CONFIG_GROUP, ONLY_TIMED_KEY)));
        onlyTimed.setBackground(ColorScheme.DARK_GRAY_COLOR);
        onlyTimed.setForeground(Color.LIGHT_GRAY);
        onlyTimed.setAlignmentX(Component.LEFT_ALIGNMENT);
        onlyTimed.addActionListener(e ->
        {
            configManager.setConfiguration(QuestTimerPlugin.CONFIG_GROUP, ONLY_TIMED_KEY, onlyTimed.isSelected());
            refresh();
        });
        header.add(onlyTimed);
        add(header, BorderLayout.NORTH);

        JPanel content = column();
        content.setBorder(BorderFactory.createEmptyBorder(0, 10, 10, 10));
        styleToggle(completedToggle);
        styleToggle(incompleteToggle);
        completedToggle.addActionListener(e -> { completedExpanded = !completedExpanded; refresh(); });
        incompleteToggle.addActionListener(e -> { incompleteExpanded = !incompleteExpanded; refresh(); });
        content.add(completedToggle);
        content.add(completedRows);
        content.add(Box.createVerticalStrut(6));
        content.add(incompleteToggle);
        content.add(incompleteRows);

        // Stops short lists from stretching to fill the panel
        JPanel holder = new JPanel(new BorderLayout());
        holder.setBackground(ColorScheme.DARK_GRAY_COLOR);
        holder.add(content, BorderLayout.NORTH);
        JScrollPane scroll = new JScrollPane(holder);
        scroll.setBorder(null);
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        add(scroll, BorderLayout.CENTER);

        new Timer(1000, e -> timerUpdates.forEach(Runnable::run)).start();
    }

    void refresh()
    {
        searchDebounce.stop();
        refreshNow();
    }

    private void refreshNow()
    {
        String query = search.getText() == null ? "" : search.getText().trim().toLowerCase(Locale.ROOT);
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
                boolean finished = plugin.getPersonalTime(quest) != null
                    || loggedIn && quest.getState(client) == QuestState.FINISHED;
                (finished ? completed : incomplete).add(quest);
            }

            Comparator<Quest> byName = Comparator.comparing(Quest::getName, String.CASE_INSENSITIVE_ORDER);
            completed.sort(byName);
            incomplete.sort(byName);
            SwingUtilities.invokeLater(() -> rebuild(completed, incomplete, !query.isEmpty()));
        });
    }

    private void rebuild(List<Quest> completed, List<Quest> incomplete, boolean searching)
    {
        rebuildTop();

        // Searching always looks through every quest
        boolean timedOnly = onlyTimed.isSelected() && !searching;
        if (timedOnly)
        {
            completed.removeIf(quest -> plugin.getPersonalTime(quest) == null);
        }

        completedRows.removeAll();
        completed.forEach(quest -> completedRows.add(row(quest)));
        if (timedOnly && completed.isEmpty())
        {
            completedRows.add(label("No times yet. Start a quest!", Color.GRAY));
        }
        incompleteRows.removeAll();
        incomplete.forEach(quest -> incompleteRows.add(row(quest)));

        boolean showCompleted = completedExpanded || searching;
        boolean showIncomplete = incompleteExpanded || searching;
        completedToggle.setText((showCompleted ? "- " : "+ ") + "Completed (" + completed.size() + ")");
        incompleteToggle.setText((showIncomplete ? "- " : "+ ") + "Incomplete (" + incomplete.size() + ")");
        completedRows.setVisible(showCompleted);
        incompleteToggle.setVisible(!timedOnly);
        incompleteRows.setVisible(showIncomplete && !timedOnly);
        revalidate();
        repaint();
    }

    private void rebuildTop()
    {
        top.removeAll();
        timerUpdates.clear();

        int timed = 0;
        int ranked = 0;
        int trophies = 0;
        double total = 0;
        for (Quest quest : Quest.values())
        {
            if (plugin.getPersonalTime(quest) != null)
            {
                timed++;
            }
            CommunityClient.Stats stats = plugin.getStats(quest);
            if (stats != null && stats.top != null)
            {
                ranked++;
                total += stats.top;
                if (stats.rank != null)
                {
                    trophies++;
                }
            }
        }

        String rank = null;
        String title = "Unranked";
        String detail = ranked + "/" + MIN_RANKED_FOR_OVERALL + " ranked quests";
        if (ranked >= MIN_RANKED_FOR_OVERALL)
        {
            double average = Math.round(100 * total / ranked) / 100.0;
            rank = average <= 1 ? "Dragon" : average <= 5 ? "Platinum"
                : average <= 15 ? "Gold" : average <= 40 ? "Silver" : "Bronze";
            title = rank;
            detail = "Top " + average + "% - " + ranked + " quests";
        }

        JPanel card = card();
        JPanel line = new JPanel(new BorderLayout(8, 0));
        line.setOpaque(false);
        line.setAlignmentX(Component.LEFT_ALIGNMENT);
        line.add(new JLabel(trophy(rank, 3)), BorderLayout.WEST);
        JPanel text = column();
        text.setOpaque(false);
        JLabel heading = label(title, Color.WHITE);
        heading.setFont(FontManager.getRunescapeBoldFont());
        text.add(heading);
        text.add(label(detail, Color.LIGHT_GRAY));
        text.add(label(timed + " timed, " + trophies + " trophies", Color.GRAY));
        line.add(text, BorderLayout.CENTER);
        card.add(line);
        top.add(card);
        top.add(Box.createVerticalStrut(6));

        if (!config.shareTimes()
            && configManager.getConfiguration(QuestTimerPlugin.CONFIG_GROUP, "shareDeclined") == null)
        {
            top.add(sharePrompt());
            top.add(Box.createVerticalStrut(6));
        }

        for (Quest quest : plugin.getTimedQuests())
        {
            boolean paused = plugin.isPaused(quest);
            JPanel box = card();
            box.add(label(quest.getName(), Color.LIGHT_GRAY));
            JLabel time = label("", paused ? Color.YELLOW : Color.WHITE);
            time.setFont(FontManager.getRunescapeBoldFont());
            Runnable update = () -> time.setText(QuestTimerOverlay.formatDuration(plugin.getElapsedMillis(quest)));
            update.run();
            timerUpdates.add(update);
            box.add(time);
            boolean unranked = plugin.isUnranked(quest);
            if (config.shareTimes())
            {
                box.add(label(unranked ? "Unranked (was paused)" : "Pausing makes this unranked",
                    unranked ? Color.ORANGE : Color.GRAY));
            }
            JButton button = new JButton(paused ? "Resume" : "Pause");
            button.setFocusPainted(false);
            button.setAlignmentX(Component.LEFT_ALIGNMENT);
            button.addActionListener(e ->
            {
                if (!paused && !unranked && config.shareTimes() && JOptionPane.showConfirmDialog(this,
                    "Pausing makes this run unranked, even if you resume. Pause anyway?",
                    "Quest Timer", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION)
                {
                    return;
                }
                clientThread.invokeLater(() -> plugin.togglePause(quest));
            });
            box.add(button);
            top.add(box);
            top.add(Box.createVerticalStrut(6));
        }
    }

    private JPanel sharePrompt()
    {
        JPanel box = card();
        box.add(label("Compare your quest times?", Color.ORANGE));
        JTextArea text = new JTextArea("Turn on community stats to see averages and ranks. Your unpaused times "
            + "are sent with a random ID. This feature submits your IP address to a 3rd-party server not "
            + "controlled or verified by RuneLite developers.");
        text.setEditable(false);
        text.setFocusable(false);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        text.setOpaque(false);
        text.setForeground(Color.LIGHT_GRAY);
        text.setFont(FontManager.getRunescapeSmallFont());
        text.setAlignmentX(Component.LEFT_ALIGNMENT);
        text.setSize(new Dimension(PluginPanel.PANEL_WIDTH - 40, Short.MAX_VALUE));
        box.add(text);
        box.add(choice("Turn on", "shareTimes", true));
        box.add(choice("No thanks", "shareDeclined", true));
        return box;
    }

    private JButton choice(String text, String key, boolean value)
    {
        JButton button = new JButton(text);
        button.setFocusPainted(false);
        button.setAlignmentX(Component.LEFT_ALIGNMENT);
        button.addActionListener(e ->
        {
            configManager.setConfiguration(QuestTimerPlugin.CONFIG_GROUP, key, value);
            refresh();
        });
        return button;
    }

    // One line per quest; click it for the details
    private JPanel row(Quest quest)
    {
        Long time = plugin.getPersonalTime(quest);
        CommunityClient.Stats stats = plugin.getStats(quest);

        JPanel row = column();
        row.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, ColorScheme.DARKER_GRAY_COLOR));

        JPanel line = new JPanel(new BorderLayout(6, 0));
        line.setOpaque(false);
        line.setAlignmentX(Component.LEFT_ALIGNMENT);
        line.setBorder(BorderFactory.createEmptyBorder(4, 2, 4, 2));
        line.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        line.setToolTipText(quest.getName());
        JLabel name = label(quest.getName(), Color.WHITE);
        if (stats != null && stats.rank != null)
        {
            name.setIcon(trophy(stats.rank, 1));
        }
        line.add(name, BorderLayout.CENTER);
        line.add(label(time == null ? "-" : QuestTimerOverlay.formatDuration(time), Color.LIGHT_GRAY),
            BorderLayout.EAST);
        line.setMaximumSize(new Dimension(Integer.MAX_VALUE, line.getPreferredSize().height));
        row.add(line);

        JPanel details = card();
        if (stats == null)
        {
            details.add(label("No community data yet", Color.GRAY));
        }
        else
        {
            details.add(label("Average: " + QuestTimerOverlay.formatDuration(stats.average * 1000L)
                + " (" + stats.count + ")", Color.LIGHT_GRAY));
            if (stats.record != null)
            {
                details.add(label("Record: " + QuestTimerOverlay.formatDuration(stats.record * 1000L), Color.LIGHT_GRAY));
            }
            if (stats.top != null)
            {
                details.add(label("#" + stats.position + " of " + stats.count
                    + (stats.rank == null ? "" : " - " + stats.rank), Color.WHITE));
            }
        }
        details.setVisible(expanded.contains(quest));
        row.add(details);

        // The listener goes on the label too, because its tooltip would otherwise catch the click
        MouseAdapter click = new MouseAdapter()
        {
            @Override
            public void mousePressed(MouseEvent e)
            {
                if (!expanded.remove(quest))
                {
                    expanded.add(quest);
                }
                details.setVisible(expanded.contains(quest));
                revalidate();
                repaint();
            }
        };
        line.addMouseListener(click);
        name.addMouseListener(click);
        return row;
    }

    private static JPanel column()
    {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBackground(ColorScheme.DARK_GRAY_COLOR);
        panel.setAlignmentX(Component.LEFT_ALIGNMENT);
        return panel;
    }

    private static JPanel card()
    {
        JPanel panel = column();
        panel.setBackground(ColorScheme.DARKER_GRAY_COLOR);
        panel.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        return panel;
    }

    private static JLabel label(String text, Color color)
    {
        JLabel label = new JLabel(text);
        label.setForeground(color);
        label.setFont(FontManager.getRunescapeSmallFont());
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        return label;
    }

    private static void styleToggle(JButton toggle)
    {
        toggle.setHorizontalAlignment(SwingConstants.LEFT);
        toggle.setForeground(Color.WHITE);
        toggle.setBackground(ColorScheme.DARKER_GRAY_COLOR);
        toggle.setFocusPainted(false);
        toggle.setBorder(BorderFactory.createEmptyBorder(7, 5, 7, 5));
        toggle.setAlignmentX(Component.LEFT_ALIGNMENT);
        toggle.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
    }

    private static ImageIcon trophy(String rank, int scale)
    {
        Color cup = "Dragon".equals(rank) ? new Color(190, 40, 40)
            : "Platinum".equals(rank) ? new Color(130, 205, 220)
            : "Gold".equals(rank) ? new Color(230, 175, 35)
            : "Silver".equals(rank) ? new Color(175, 175, 190)
            : "Bronze".equals(rank) ? new Color(176, 112, 60)
            : new Color(85, 85, 85);
        BufferedImage image = new BufferedImage(12 * scale, 12 * scale, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        for (int y = 0; y < 12; y++)
        {
            for (int x = 0; x < 12; x++)
            {
                char pixel = TROPHY[y].charAt(x);
                if (pixel == '.')
                {
                    continue;
                }
                g.setColor(pixel == 'O' ? new Color(20, 16, 24)
                    : pixel == 'L' ? cup.brighter() : pixel == 'S' ? cup.darker() : cup);
                g.fillRect(x * scale, y * scale, scale, scale);
            }
        }
        g.dispose();
        return new ImageIcon(image);
    }
}
