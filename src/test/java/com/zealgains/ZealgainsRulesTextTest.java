package com.zealgains;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Checks the ZG Rules text in every language, so a typo in a translation shows up when building instead of in game.
 */
public class ZealgainsRulesTextTest
{
	private static final ZealgainsConfig.RulesLanguage EN = ZealgainsConfig.RulesLanguage.ENGLISH;

	private static List<ZealgainsConfig.RulesLanguage> translations()
	{
		List<ZealgainsConfig.RulesLanguage> out = new ArrayList<>(Arrays.asList(ZealgainsConfig.RulesLanguage.values()));
		out.remove(EN);
		return out;
	}

	private static String[] lines(ZealgainsConfig.RulesLanguage lang)
	{
		return ZealgainsRulesText.rulesText(lang);
	}

	// Every **bold**, __underline__ and *italic* marker is closed on the same line
	@Test
	public void markersAreBalanced()
	{
		for (ZealgainsConfig.RulesLanguage lang : ZealgainsConfig.RulesLanguage.values())
		{
			for (String line : lines(lang))
			{
				String rest = line;
				int bold = count(rest, "**");
				rest = rest.replace("**", "");
				int underline = count(rest, "__");
				rest = rest.replace("__", "");
				int italic = count(rest, "*");
				if (bold % 2 != 0 || underline % 2 != 0 || italic % 2 != 0)
				{
					fail(lang + ": unclosed ** / __ / * in: " + line);
				}
			}
		}
	}

	// Each translation has the same sections, bullets and steps as English, in the same order, plus the Key Times
	// glossary hint and the glossary section at the end
	@Test
	public void translationsMatchEnglishStructure()
	{
		List<Character> english = shape(Arrays.asList(lines(EN)));
		for (ZealgainsConfig.RulesLanguage lang : translations())
		{
			List<String> text = new ArrayList<>(Arrays.asList(lines(lang)));

			int glossaryTab = lastIndexStartingWith(text, "@tab ");
			assertTrue(lang + ": glossary must follow a blank line and a divider",
				glossaryTab >= 2 && text.get(glossaryTab - 1).equals("---") && text.get(glossaryTab - 2).isEmpty());
			List<String> body = new ArrayList<>(text.subList(0, glossaryTab - 2));

			int hint = lastIndexStartingWith(body, "> ");
			assertTrue(lang + ": Key Times box needs the glossary hint", hint >= 0);
			body.remove(hint);

			assertEquals(lang + ": sections/bullets/steps differ from English", english, shape(body));
		}
	}

	@Test
	public void tabs()
	{
		assertEquals(5, countStartingWith(lines(EN), "@tab "));
		for (ZealgainsConfig.RulesLanguage lang : translations())
		{
			assertEquals(lang + ": 5 tabs + glossary", 6, countStartingWith(lines(lang), "@tab "));
		}
	}

	// The glossary explains the English words the rest of the plugin uses
	@Test
	public void glossaryCoversPluginTerms()
	{
		String[] terms = {"**call", "**r1", "**kill**", "**frags", "**fragger**", "**dump", "**avatar**", "**runner"};
		for (ZealgainsConfig.RulesLanguage lang : translations())
		{
			List<String> text = Arrays.asList(lines(lang));
			String glossary = String.join("\n", text.subList(lastIndexStartingWith(text, "@tab "), text.size()));
			for (String term : terms)
			{
				assertTrue(lang + ": glossary is missing " + term, glossary.contains(term));
			}
		}
	}

	// French puts a no-break space before : ? ! so the mark can't wrap onto a line of its own
	@Test
	public void frenchPunctuationUsesNoBreakSpace()
	{
		Pattern breakable = Pattern.compile(" [?!:]");
		for (String line : lines(ZealgainsConfig.RulesLanguage.FRENCH))
		{
			assertFalse("French: use \\u00A0 before : ? ! in: " + line, breakable.matcher(line).find());
		}
	}

	// Discord-only bits (channel links, role pings) stay out of the plugin
	@Test
	public void noDiscordMentions()
	{
		for (ZealgainsConfig.RulesLanguage lang : ZealgainsConfig.RulesLanguage.values())
		{
			for (String line : lines(lang))
			{
				assertFalse(lang + ": Discord mention in: " + line,
					line.contains("<#") || line.contains("<@") || line.toLowerCase().contains("speak-to-an-admin"));
			}
		}
	}

	// Only {red} {blue} {warn} colour markers, each closed with {/} on the same line, never nested
	@Test
	public void colourMarkersAreKnownAndClosed()
	{
		Pattern marker = Pattern.compile("\\{[^}]*}");
		for (ZealgainsConfig.RulesLanguage lang : ZealgainsConfig.RulesLanguage.values())
		{
			for (String line : lines(lang))
			{
				boolean open = false;
				java.util.regex.Matcher m = marker.matcher(line);
				while (m.find())
				{
					String tag = m.group();
					if (tag.equals("{/}"))
					{
						assertTrue(lang + ": {/} without an opening colour in: " + line, open);
						open = false;
					}
					else if (tag.equals("{red}") || tag.equals("{blue}") || tag.equals("{warn}") || tag.equals("{yellow}"))
					{
						assertFalse(lang + ": colour opened twice in: " + line, open);
						open = true;
					}
					else
					{
						fail(lang + ": unknown marker " + tag + " in: " + line);
					}
				}
				assertFalse(lang + ": colour not closed with {/} in: " + line, open);
			}
		}
	}

	// Every language has the red Zero Tolerance box, rules 1-7 in the Rules tab and 1-3 in the Fraggers tab
	@Test
	public void zeroToleranceBoxAndRuleNumbers()
	{
		for (ZealgainsConfig.RulesLanguage lang : ZealgainsConfig.RulesLanguage.values())
		{
			assertTrue(lang + ": Zero Tolerance box missing", countStartingWith(lines(lang), "!> ") >= 3);
			List<Integer> numbers = new ArrayList<>();
			int tabIndex = -1;
			for (String line : lines(lang))
			{
				if (line.startsWith("@tab "))
				{
					tabIndex++;
				}
				// Tab 2 is the In Game tab, whose numbered lines are steps, not rules
				else if (tabIndex != 2 && line.matches("^\\d+\\. .*"))
				{
					numbers.add(Integer.parseInt(line.substring(0, line.indexOf('.'))));
				}
			}
			assertEquals(lang + ": rule numbers", Arrays.asList(1, 2, 3, 4, 5, 6, 7, 1, 2, 3), numbers);
		}
	}

	@Test
	public void titleAndSearchHintForEveryLanguage()
	{
		for (ZealgainsConfig.RulesLanguage lang : ZealgainsConfig.RulesLanguage.values())
		{
			assertFalse(ZealgainsRulesText.title(lang).isEmpty());
			assertFalse(ZealgainsRulesText.searchHint(lang).isEmpty());
		}
	}

	// One letter per line, by line type, ignoring the words
	private static List<Character> shape(List<String> lines)
	{
		List<Character> out = new ArrayList<>();
		for (String line : lines)
		{
			String l = line;
			char prefix = ' ';
			if (l.startsWith("!> ") || l.equals("!>"))
			{
				prefix = 'Z';
				l = l.length() > 3 ? l.substring(3) : "";
			}
			else if (l.startsWith("> ") || l.equals(">"))
			{
				prefix = 'K';
				l = l.length() > 2 ? l.substring(2) : "";
			}
			char type;
			String t = l.trim();
			if (l.startsWith("  | "))
			{
				type = 'c';
			}
			else if (t.isEmpty())
			{
				type = '_';
			}
			else if (t.startsWith("@tab "))
			{
				type = 'T';
			}
			else if (t.equals("---"))
			{
				type = '-';
			}
			else if (t.startsWith("### "))
			{
				type = 'H';
			}
			else if (l.startsWith("  - "))
			{
				type = 's';
			}
			else if (t.startsWith("- "))
			{
				type = 'b';
			}
			else if (t.matches("^\\d+\\. .*"))
			{
				type = t.charAt(0);
			}
			else
			{
				type = 'p';
			}
			if (prefix != ' ')
			{
				out.add(prefix);
			}
			out.add(type);
		}
		return out;
	}

	private static int count(String s, String part)
	{
		int n = 0;
		int i = 0;
		while ((i = s.indexOf(part, i)) >= 0)
		{
			n++;
			i += part.length();
		}
		return n;
	}

	private static int countStartingWith(String[] lines, String prefix)
	{
		int n = 0;
		for (String l : lines)
		{
			if (l.startsWith(prefix))
			{
				n++;
			}
		}
		return n;
	}

	private static int lastIndexStartingWith(List<String> lines, String prefix)
	{
		for (int i = lines.size() - 1; i >= 0; i--)
		{
			if (lines.get(i).startsWith(prefix))
			{
				return i;
			}
		}
		return -1;
	}
}
