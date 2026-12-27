package com.modboard;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;

/**
 * Text helpers used by the mod menu: description cleanup, word wrapping with ellipsis and
 * small decorative utilities. Kept free of screen state so it can be reused by the layout code.
 */
public final class ModText {
    private static final Pattern MARKDOWN_LINK = Pattern.compile("\\[([^\\]]+)]\\(([^)]+)\\)");
    private static final Pattern HEADING_PREFIX = Pattern.compile("(?m)^#{1,6}\\s+");
    private static final Pattern SPACES = Pattern.compile("[ \\t\\x0B\\f\\r]+");

    private ModText() {}

    /**
     * Cleans a raw mod description: removes Minecraft formatting codes and the most common
     * Markdown decorations, normalizes line endings and trims blank lines. Newlines are kept
     * because the details view renders paragraphs separately.
     */
    public static String cleanDescription(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String text = ChatFormatting.stripFormatting(raw);
        if (text == null) {
            return "";
        }
        text = text.replace("\r\n", "\n").replace('\r', '\n');
        text = MARKDOWN_LINK.matcher(text).replaceAll("$1");
        text = text.replace("**", "").replace("__", "").replace("`", "");
        text = HEADING_PREFIX.matcher(text).replaceAll("");
        text = SPACES.matcher(text).replaceAll(" ");

        StringBuilder cleaned = new StringBuilder(text.length());
        int blankLines = 0;
        for (String line : text.split("\n", -1)) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                blankLines++;
                if (blankLines <= 1 && cleaned.length() > 0) {
                    cleaned.append('\n');
                }
            } else {
                blankLines = 0;
                if (cleaned.length() > 0 && cleaned.charAt(cleaned.length() - 1) != '\n') {
                    cleaned.append('\n');
                }
                cleaned.append(trimmed);
            }
        }
        return cleaned.toString().trim();
    }

    /** Collapses all whitespace (including newlines) into single spaces. */
    public static String singleLine(@Nullable String text) {
        if (text == null) {
            return "";
        }
        return text.replaceAll("\\s+", " ").trim();
    }

    public static String stripFormatting(@Nullable String text) {
        if (text == null) {
            return "";
        }
        String stripped = ChatFormatting.stripFormatting(text);
        return stripped == null ? "" : stripped;
    }

    public static int measure(Font font, String text, boolean bold) {
        if (text.isEmpty()) {
            return 0;
        }
        return bold ? font.width(Component.literal(text).withStyle(ChatFormatting.BOLD)) : font.width(text);
    }

    /**
     * Wraps text into lines that fit into {@code maxWidth}. Explicit newlines start a new
     * paragraph; blank lines are preserved as empty strings. Overlong words are split by
     * characters, so even unbroken URLs fit.
     */
    public static List<String> wrapAll(Font font, @Nullable String text, int maxWidth, boolean bold) {
        List<String> lines = new ArrayList<>();
        if (text == null || text.isEmpty() || maxWidth <= 0) {
            return lines;
        }
        String[] paragraphs = text.split("\n", -1);
        for (int i = 0; i < paragraphs.length; i++) {
            String paragraph = paragraphs[i].trim();
            if (paragraph.isEmpty()) {
                lines.add("");
                continue;
            }
            wrapParagraph(font, paragraph, maxWidth, bold, lines);
        }
        // Remove leading/trailing empty lines.
        while (!lines.isEmpty() && lines.get(0).isEmpty()) {
            lines.remove(0);
        }
        while (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) {
            lines.remove(lines.size() - 1);
        }
        return lines;
    }

    /**
     * Wraps a single-line text and limits it to {@code maxLines}. When the text does not fit,
     * the last visible line is shortened and ends with an ellipsis.
     */
    public static List<String> wrapLimited(Font font, @Nullable String text, int maxWidth, int maxLines, boolean bold) {
        if (maxLines <= 0 || maxWidth <= 0 || text == null || text.isEmpty()) {
            return List.of();
        }
        // Stop as soon as we have one line more than needed: wrapping a huge description in
        // full only to throw away everything after the third line was a major lag source.
        List<String> all = new ArrayList<>(maxLines + 1);
        wrapCapped(font, text, maxWidth, bold, maxLines + 1, all);
        while (!all.isEmpty() && all.get(0).isEmpty()) {
            all.remove(0);
        }
        while (!all.isEmpty() && all.get(all.size() - 1).isEmpty()) {
            all.remove(all.size() - 1);
        }
        if (all.size() <= maxLines) {
            return all;
        }
        List<String> limited = new ArrayList<>(all.subList(0, maxLines));
        String last = limited.get(maxLines - 1);
        limited.set(maxLines - 1, ellipsize(font, last, maxWidth, bold));
        return limited;
    }

    /** Wraps at most {@code cap} lines into {@code out}; returns true if it had to stop early. */
    private static boolean wrapCapped(Font font, String text, int maxWidth, boolean bold, int cap, List<String> out) {
        String[] paragraphs = text.split("\n", -1);
        for (String raw : paragraphs) {
            if (out.size() >= cap) {
                return true;
            }
            String paragraph = raw.trim();
            if (paragraph.isEmpty()) {
                out.add("");
                continue;
            }
            if (wrapParagraphCapped(font, paragraph, maxWidth, bold, cap, out)) {
                return true;
            }
        }
        return out.size() >= cap;
    }

    private static boolean wrapParagraphCapped(Font font, String paragraph, int maxWidth, boolean bold,
                                               int cap, List<String> out) {
        String[] words = paragraph.split(" +");
        StringBuilder line = new StringBuilder();
        for (String word : words) {
            if (word.isEmpty()) {
                continue;
            }
            if (line.length() == 0) {
                if (appendWordCapped(font, word, maxWidth, bold, line, out, cap)) {
                    return true;
                }
                continue;
            }
            String candidate = line + " " + word;
            if (measure(font, candidate, bold) <= maxWidth) {
                line.append(' ').append(word);
            } else {
                out.add(line.toString());
                if (out.size() >= cap) {
                    return true;
                }
                line.setLength(0);
                if (appendWordCapped(font, word, maxWidth, bold, line, out, cap)) {
                    return true;
                }
            }
        }
        if (line.length() > 0) {
            out.add(line.toString());
            return out.size() >= cap;
        }
        return false;
    }

    private static boolean appendWordCapped(Font font, String word, int maxWidth, boolean bold,
                                            StringBuilder line, List<String> out, int cap) {
        if (measure(font, word, bold) <= maxWidth) {
            line.append(word);
            return false;
        }
        StringBuilder chunk = new StringBuilder();
        for (int i = 0; i < word.length(); ) {
            int cp = word.codePointAt(i);
            String piece = new String(Character.toChars(cp));
            if (chunk.length() > 0 && measure(font, chunk + piece, bold) > maxWidth) {
                out.add(chunk.toString());
                if (out.size() >= cap) {
                    return true;
                }
                chunk.setLength(0);
            }
            chunk.append(piece);
            i += Character.charCount(cp);
        }
        line.append(chunk);
        return false;
    }

    private static void wrapParagraph(Font font, String paragraph, int maxWidth, boolean bold, List<String> out) {
        String[] words = paragraph.split(" +");
        StringBuilder line = new StringBuilder();
        for (String word : words) {
            if (word.isEmpty()) {
                continue;
            }
            if (line.length() == 0) {
                appendWord(font, word, maxWidth, bold, line, out);
                continue;
            }
            String candidate = line + " " + word;
            if (measure(font, candidate, bold) <= maxWidth) {
                line.append(' ').append(word);
            } else {
                out.add(line.toString());
                line.setLength(0);
                appendWord(font, word, maxWidth, bold, line, out);
            }
        }
        if (line.length() > 0) {
            out.add(line.toString());
        }
    }

    private static void appendWord(Font font, String word, int maxWidth, boolean bold, StringBuilder line, List<String> out) {
        if (measure(font, word, bold) <= maxWidth) {
            line.append(word);
            return;
        }
        // Break an overlong word (URL, long identifier, ...) into character chunks.
        StringBuilder chunk = new StringBuilder();
        for (int i = 0; i < word.length(); ) {
            int cp = word.codePointAt(i);
            String piece = new String(Character.toChars(cp));
            if (chunk.length() > 0 && measure(font, chunk + piece, bold) > maxWidth) {
                out.add(chunk.toString());
                chunk.setLength(0);
            }
            chunk.append(piece);
            i += Character.charCount(cp);
        }
        line.append(chunk);
    }

    /** Shortens the text with "..." so that it fits into {@code maxWidth}. */
    public static String ellipsize(Font font, @Nullable String text, int maxWidth, boolean bold) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        if (measure(font, text, bold) <= maxWidth) {
            return text;
        }
        String ellipsis = "...";
        if (measure(font, ellipsis, bold) > maxWidth) {
            return "";
        }
        int low = 0;
        int high = text.length();
        while (low < high) {
            int mid = (low + high + 1) >>> 1;
            int safeMid = mid;
            if (safeMid < text.length() && Character.isLowSurrogate(text.charAt(safeMid))) {
                safeMid--;
            }
            if (safeMid <= 0) {
                break;
            }
            String candidate = text.substring(0, safeMid).stripTrailing() + ellipsis;
            if (measure(font, candidate, bold) <= maxWidth) {
                low = safeMid;
            } else {
                high = safeMid - 1;
            }
        }
        return text.substring(0, low).stripTrailing() + ellipsis;
    }

    /** Two uppercase characters used as a placeholder icon for mods without a logo. */
    public static String initials(@Nullable String name) {
        String clean = stripFormatting(name).trim();
        if (clean.isEmpty()) {
            return "?";
        }
        String[] parts = clean.split("[^\\p{L}\\p{N}]+");
        List<String> tokens = new ArrayList<>();
        for (String part : parts) {
            if (!part.isEmpty()) {
                tokens.add(part);
            }
        }
        if (tokens.isEmpty()) {
            return "?";
        }
        StringBuilder result = new StringBuilder(4);
        if (tokens.size() >= 2) {
            appendFirst(result, tokens.get(0));
            appendFirst(result, tokens.get(1));
        } else {
            String token = tokens.get(0);
            int i = 0;
            while (i < token.length() && result.codePointCount(0, result.length()) < 2) {
                int cp = token.codePointAt(i);
                result.appendCodePoint(cp);
                i += Character.charCount(cp);
            }
        }
        return result.toString().toUpperCase(Locale.ROOT);
    }

    private static void appendFirst(StringBuilder target, String token) {
        if (token.isEmpty()) {
            return;
        }
        target.appendCodePoint(token.codePointAt(0));
    }

    /** Formats a card scale as a percentage, e.g. {@code 1.25 -> "125%"}. */
    public static String percent(double value) {
        return Math.round(value * 100.0D) + "%";
    }
}
