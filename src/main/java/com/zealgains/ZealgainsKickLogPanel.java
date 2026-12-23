package com.zealgains;

import net.runelite.client.config.ConfigManager;
import net.runelite.client.ui.PluginPanel;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Side panel list of the kicks logged this session (ported from the Kick History plugin).
 * The time and date formats are picked here rather than in the config panel, since they only affect this list.
 */
class ZealgainsKickLogPanel extends PluginPanel
{
	private static final String CONFIG_GROUP = "zealgains";

	// Oldest entries are removed once the log holds this many kicks
	private static final int MAX_ENTRIES = 200;

	private static final class Entry
	{
		final LocalDateTime time;
		final String name;

		Entry(LocalDateTime time, String name)
		{
			this.time = time;
			this.name = name;
		}
	}

	private final ZealgainsConfig config;
	private final ConfigManager configManager;
	private final JTextArea logArea = new JTextArea();
	private final JComboBox<ZealgainsConfig.KickLogTimeFormat> timeBox =
		new JComboBox<>(ZealgainsConfig.KickLogTimeFormat.values());
	private final JComboBox<ZealgainsConfig.KickLogDateFormat> dateBox =
		new JComboBox<>(ZealgainsConfig.KickLogDateFormat.values());
	// Logged kicks, oldest first (EDT only). Kept so the list can be redrawn when a format changes.
	private final Deque<Entry> entries = new ArrayDeque<>();
	// True while syncFormats() sets the boxes, so their listeners don't write the value straight back
	private boolean syncing;

	ZealgainsKickLogPanel(ZealgainsConfig config, ConfigManager configManager)
	{
		super();
		this.config = config;
		this.configManager = configManager;

		setBorder(new EmptyBorder(10, 10, 10, 10));
		setLayout(new BorderLayout());

		JPanel topPanel = new JPanel();
		topPanel.setLayout(new BoxLayout(topPanel, BoxLayout.Y_AXIS));
		topPanel.setBorder(new EmptyBorder(0, 0, 10, 0));

		JLabel title = new JLabel("Kick Log");
		title.setForeground(Color.WHITE);
		title.setAlignmentX(Component.CENTER_ALIGNMENT);

		JLabel subTitle = new JLabel("Date | Time | Target");
		subTitle.setForeground(Color.LIGHT_GRAY);
		subTitle.setAlignmentX(Component.CENTER_ALIGNMENT);

		topPanel.add(title);
		topPanel.add(Box.createRigidArea(new Dimension(0, 2)));
		topPanel.add(subTitle);
		topPanel.add(Box.createRigidArea(new Dimension(0, 8)));
		topPanel.add(buildFormatPanel());
		add(topPanel, BorderLayout.NORTH);

		logArea.setEditable(false);
		logArea.setLineWrap(true);
		logArea.setWrapStyleWord(true);
		logArea.setBackground(new Color(40, 40, 40));
		logArea.setForeground(Color.WHITE);
		logArea.setMargin(new Insets(5, 5, 5, 5));

		add(new JScrollPane(logArea), BorderLayout.CENTER);

		JButton copyBtn = new JButton("Copy All");
		copyBtn.addActionListener(e ->
			Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(logArea.getText()), null));

		JButton clearBtn = new JButton("Clear Log");
		clearBtn.addActionListener(e ->
		{
			logArea.setText("");
			entries.clear();
		});

		JPanel buttonPanel = new JPanel(new GridLayout(1, 2, 5, 0));
		buttonPanel.add(copyBtn);
		buttonPanel.add(clearBtn);
		add(buttonPanel, BorderLayout.SOUTH);

		syncFormats();
	}

	// "Time" / "Date" labels with a dropdown each; a change is saved to the (hidden) config key
	private JPanel buildFormatPanel()
	{
		timeBox.setToolTipText("Time format in this list");
		dateBox.setToolTipText("Date format in this list");
		timeBox.setFocusable(false);
		dateBox.setFocusable(false);

		timeBox.addActionListener(e ->
		{
			Object selected = timeBox.getSelectedItem();
			if (!syncing && selected instanceof ZealgainsConfig.KickLogTimeFormat)
			{
				configManager.setConfiguration(CONFIG_GROUP, "kickLogTimeFormat",
					((ZealgainsConfig.KickLogTimeFormat) selected).name());
				redraw();
			}
		});
		dateBox.addActionListener(e ->
		{
			Object selected = dateBox.getSelectedItem();
			if (!syncing && selected instanceof ZealgainsConfig.KickLogDateFormat)
			{
				configManager.setConfiguration(CONFIG_GROUP, "kickLogDateFormat",
					((ZealgainsConfig.KickLogDateFormat) selected).name());
				redraw();
			}
		});

		JPanel panel = new JPanel(new GridBagLayout());
		panel.setAlignmentX(Component.CENTER_ALIGNMENT);
		GridBagConstraints c = new GridBagConstraints();
		c.insets = new Insets(2, 0, 2, 6);
		c.anchor = GridBagConstraints.WEST;

		c.gridx = 0;
		c.gridy = 0;
		panel.add(formatLabel("Time"), c);
		c.gridy = 1;
		panel.add(formatLabel("Date"), c);

		c.gridx = 1;
		c.weightx = 1;
		c.fill = GridBagConstraints.HORIZONTAL;
		c.insets = new Insets(2, 0, 2, 0);
		c.gridy = 0;
		panel.add(timeBox, c);
		c.gridy = 1;
		panel.add(dateBox, c);
		return panel;
	}

	private static JLabel formatLabel(String text)
	{
		JLabel label = new JLabel(text);
		label.setForeground(Color.LIGHT_GRAY);
		return label;
	}

	// Safe to call from any thread. Sets the dropdowns to the saved formats (e.g. after a profile switch)
	// and redraws the list in them.
	void syncFormats()
	{
		SwingUtilities.invokeLater(() ->
		{
			syncing = true;
			try
			{
				timeBox.setSelectedItem(config.kickLogTimeFormat());
				dateBox.setSelectedItem(config.kickLogDateFormat());
			}
			finally
			{
				syncing = false;
			}
			redraw();
		});
	}

	// Safe to call from any thread; the update runs on the Swing thread
	void addKick(String name)
	{
		Entry entry = new Entry(LocalDateTime.now(), name);

		SwingUtilities.invokeLater(() ->
		{
			entries.addLast(entry);
			if (entries.size() > MAX_ENTRIES)
			{
				// Drop the oldest entries and redraw (rare: only after 200 kicks in one session)
				while (entries.size() > MAX_ENTRIES)
				{
					entries.removeFirst();
				}
				redraw();
			}
			else
			{
				logArea.append(format(entry));
				logArea.setCaretPosition(logArea.getDocument().getLength());
			}
			revalidate();
			repaint();
		});
	}

	// EDT only. Rebuilds the whole list in the formats currently selected.
	private void redraw()
	{
		StringBuilder sb = new StringBuilder();
		for (Entry entry : entries)
		{
			sb.append(format(entry));
		}
		logArea.setText(sb.toString());
		logArea.setCaretPosition(logArea.getDocument().getLength());
	}

	// Date line, name line, blank line
	private String format(Entry entry)
	{
		return String.format("%s | %s\n%s\n\n",
			formatDate(entry.time, selectedDateFormat()), formatTime(entry.time, selectedTimeFormat()), entry.name);
	}

	private ZealgainsConfig.KickLogTimeFormat selectedTimeFormat()
	{
		Object selected = timeBox.getSelectedItem();
		return selected instanceof ZealgainsConfig.KickLogTimeFormat
			? (ZealgainsConfig.KickLogTimeFormat) selected : config.kickLogTimeFormat();
	}

	private ZealgainsConfig.KickLogDateFormat selectedDateFormat()
	{
		Object selected = dateBox.getSelectedItem();
		return selected instanceof ZealgainsConfig.KickLogDateFormat
			? (ZealgainsConfig.KickLogDateFormat) selected : config.kickLogDateFormat();
	}

	private static String formatDate(LocalDateTime date, ZealgainsConfig.KickLogDateFormat format)
	{
		if (format == ZealgainsConfig.KickLogDateFormat.NUMERIC)
		{
			return date.format(DateTimeFormatter.ofPattern("MM/dd/yyyy"));
		}
		return date.format(DateTimeFormatter.ofPattern("MMMM d")) + getDaySuffix(date.getDayOfMonth());
	}

	private static String formatTime(LocalDateTime time, ZealgainsConfig.KickLogTimeFormat format)
	{
		if (format == ZealgainsConfig.KickLogTimeFormat.TWENTY_FOUR_HOUR)
		{
			return time.format(DateTimeFormatter.ofPattern("HH:mm"));
		}
		return time.format(DateTimeFormatter.ofPattern("h:mm a"));
	}

	private static String getDaySuffix(int n)
	{
		if (n >= 11 && n <= 13)
		{
			return "th";
		}
		switch (n % 10)
		{
			case 1:
				return "st";
			case 2:
				return "nd";
			case 3:
				return "rd";
			default:
				return "th";
		}
	}
}
