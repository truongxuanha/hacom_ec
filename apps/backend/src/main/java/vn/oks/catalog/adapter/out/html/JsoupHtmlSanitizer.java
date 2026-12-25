package vn.oks.catalog.adapter.out.html;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.safety.Cleaner;
import org.jsoup.safety.Safelist;
import org.jsoup.select.Evaluator;
import org.jsoup.select.NodeVisitor;
import org.jsoup.select.QueryParser;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import vn.oks.catalog.application.port.out.HtmlSanitizer;
import vn.oks.catalog.domain.CatalogErrorCode;
import vn.oks.shared.error.DomainException;

/** Lets through what is listed here and nothing else (spec section 6). */
@Component
class JsoupHtmlSanitizer implements HtmlSanitizer {

    private static final Cleaner CLEANER = new Cleaner(allowed());

    /** Stands for every block that is not allowed itself, until its text is in paragraphs. */
    private static final String GROUP = "div";

    private static final Cleaner KEEPING_GROUPS = new Cleaner(allowed().addTags(GROUP));

    /**
     * Checked on top of the protocols above, which are only the start of the text: the address of a page needs a host as
     * well, or a browser completes it with the site it is on.
     */
    private static final Pattern LINK = Pattern.compile("(?is)(https?://[^\\s/\\\\?#]|mailto:|tel:).+");

    private static final Pattern PICTURE = Pattern.compile("(?is)https://[^\\s/\\\\?#].+");
    private static final Pattern CONTACT = Pattern.compile("(?is)(mailto|tel):.*");

    /** 1 to 1000, which is also where browsers stop counting the columns of a cell. */
    private static final Pattern SPAN = Pattern.compile("[1-9][0-9]{0,2}|1000");

    /** What a width or height may be in the HTML that is stored. */
    static final Pattern PIXELS = Pattern.compile("[1-9][0-9]{0,4}");

    private static final Pattern TEMPLATE_TAG = Pattern.compile("(?i)<(/?)template");

    private static final String RENAMED_TEMPLATE = "x-template";

    /** Elements whose content is no text of the description. */
    private static final String NOT_TEXT =
            "script, style, iframe, object, embed, template, noscript, svg, math, title, textarea, select, "
                    + RENAMED_TEMPLATE;

    private static final Evaluator REMOVED = QueryParser.parse(NOT_TEXT);

    /** What says the same with an allowed element. A page has one h1, the name of the product. */
    private static final Map<String, String> REPLACED =
            Map.of("h1", "h2", "h5", "h4", "h6", "h4", "b", "strong", "i", "em", "menu", "ul", "dir", "ul");

    /** What a browser puts on lines of its own, as far as it is not allowed or replaced. */
    private static final String OTHER_BLOCKS =
            "address, article, aside, blockquote, center, dd, details, dialog, dl, dt,"
                    + " fieldset, figcaption, figure, footer, form, header, hgroup, hr, legend, listing, main, nav, optgroup, option,"
                    + " pre, search, section, summary, xmp";

    private static final Set<String> TABLE_PARTS = Set.of("table", "thead", "tbody", "tfoot", "tr");

    private static final Set<String> ALLOWED_BLOCKS = Set.of(
            "p", "h2", "h3", "h4", "ul", "ol", "li", "table", "caption", "thead", "tbody", "tfoot", "tr", "th", "td");

    private static final Set<String> PARTS = Set.of("caption", "thead", "tbody", "tfoot", "tr", "th", "td", "li");
    private static final Set<String> WITH_PARTS = Set.of("table", "thead", "tbody", "tfoot", "tr", "ul", "ol");

    /**
     * Far more than a description needs: 7 levels were the most in 63 of the old shop. Beyond 512 the parser, like browsers, closes
     * elements that are still open. It opens the inline ones again in every block that follows, so the text would come back
     * with more elements every time it is read.
     */
    private static final int MAX_NESTING = 32;

    private static final Set<String> NOT_COUNTED = Set.of(GROUP, "p", "br", "img");

    private static final Set<String> PREFORMATTED = Set.of("pre", "listing", "xmp");

    private static final Pattern NEW_LINE = Pattern.compile("\\r\\n?|\\n");

    private static final Set<String> OWN_HOSTS = Set.of("oks.com.vn", "www.oks.com.vn");

    /**
     * Two are enough for nearly everything: one that cleans and one that finds nothing left to do. Dropping an element can
     * leave its neighbours nested in a way that is read differently the next time, which takes a few more.
     */
    private static final int MAX_PASSES = 10;

    /** Characters of an address in a report; one that holds the picture itself has millions. */
    private static final int MAX_REPORTED = 200;

    private static Safelist allowed() {
        return new Safelist()
                .addTags("p", "h2", "h3", "h4", "ul", "ol", "li", "strong", "em", "sub", "sup", "br", "a", "img")
                .addTags("table", "caption", "thead", "tbody", "tfoot", "tr", "th", "td")
                .addAttributes("th", "colspan", "rowspan")
                .addAttributes("td", "colspan", "rowspan")
                .addAttributes("a", "href")
                .addAttributes("img", "src", "alt", "width", "height")
                .addProtocols("a", "href", "http", "https", "mailto", "tel")
                .addProtocols("img", "src", "https");
    }

    @Override
    public @Nullable String sanitize(@Nullable String html) {
        String before = html;
        for (int pass = 0; before != null && pass < MAX_PASSES; pass++) {
            String after = clean(before);
            if (before.equals(after)) {
                return after;
            }
            before = after;
        }
        // Safe after any number of passes; at worst the next edit finds a difference.
        return before;
    }

    @Override
    public Imported sanitizeImported(@Nullable String html, UnaryOperator<String> pictureAddress) {
        if (html == null) {
            return new Imported(null, List.of());
        }
        List<String> dropped = new ArrayList<>();
        String clean = clean(html, dirty -> {
            for (Element picture : dirty.select("img")) {
                picture.attr("src", pictureAddress.apply(picture.attr("src")));
                if (picture.closest(REMOVED) != null || !isKept(picture)) {
                    dropped.add(shortened(picture.attr("src")));
                }
            }
        });
        return new Imported(sanitize(clean), dropped);
    }

    /** By the rules of the cleaning itself, so that nothing it drops goes unreported. */
    private static boolean isKept(Element picture) {
        Document alone = Document.createShell("");
        alone.body().appendChild(picture.clone());
        return withoutUselessElements(KEEPING_GROUPS.clean(alone)).selectFirst("img") != null;
    }

    private static String shortened(String address) {
        return address.length() <= MAX_REPORTED ? address : address.substring(0, MAX_REPORTED) + "…";
    }

    private static @Nullable String clean(String html) {
        return clean(html, dirty -> {});
    }

    /** @param prepare changes the document before anything is dropped */
    private static @Nullable String clean(String html, Consumer<Document> prepare) {
        Document dirty = parse(html);
        prepare.accept(dirty);
        dirty.select(NOT_TEXT).remove();
        REPLACED.forEach((from, to) -> dirty.select(from).forEach(element -> element.tagName(to)));
        showNewLinesOfPreformattedText(dirty);
        dirty.select(OTHER_BLOCKS).forEach(element -> element.tagName(GROUP));

        Document grouped = withoutUselessElements(KEEPING_GROUPS.clean(dirty));
        putTextOfGroupsIntoParagraphs(grouped.body());
        Document clean = CLEANER.clean(grouped);
        for (Element link : clean.select("a[href]")) {
            if (isForeign(link.attr("href"))) {
                link.attr("rel", "noopener nofollow");
            }
        }
        clean.select("img").forEach(picture -> keepOnly(PIXELS, picture, "width", "height"));
        clean.select("td, th").forEach(cell -> keepOnly(SPAN, cell, "colspan", "rowspan"));
        if (isEmpty(clean.body())) {
            return null;
        }
        clean.outputSettings().prettyPrint(false).charset(StandardCharsets.UTF_8);
        return clean.body().html().strip();
    }

    private static Document parse(String html) {
        try {
            return Jsoup.parseBodyFragment(html);
        } catch (RuntimeException e) {
            // jsoup 1.24.1 fails on some templates at the greatest depth it allows.
            // Under another name they are elements like any other, and dropped all the same.
            return parseWithoutTemplates(html);
        }
    }

    private static Document parseWithoutTemplates(String html) {
        try {
            return Jsoup.parseBodyFragment(TEMPLATE_TAG.matcher(html).replaceAll("<$1" + RENAMED_TEMPLATE));
        } catch (RuntimeException e) {
            // At that depth it also loses count of blocks inside inline elements. Whoever sent this has to be told, and
            // it must not look like a fault of ours.
            throw new DomainException(
                    CatalogErrorCode.INVALID_PRODUCT,
                    "The description cannot be read as HTML; its elements are nested too deep.",
                    e);
        }
    }

    /**
     * Without links that lead nowhere, pictures that cannot be shown and what is nested too deep. The text of all of them
     * stays.
     */
    private static Document withoutUselessElements(Document clean) {
        List<Element> useless = new ArrayList<>(clean.select("a, img").stream()
                .filter(element -> element.nameIs("img")
                        ? !PICTURE.matcher(element.attr("src")).matches()
                        : !LINK.matcher(element.attr("href")).matches())
                .toList());
        useless.addAll(nestedTooDeep(clean.body()));
        if (useless.isEmpty()) {
            return clean;
        }
        // Left to the cleaner, which goes through the document once. Taking them out one by one moves all that
        // follow each time: ten seconds for a description full of them.
        useless.forEach(element -> element.tagName(isBlock(element) ? GROUP : "span"));
        return KEEPING_GROUPS.clean(clean);
    }

    /**
     * What has {@link #MAX_NESTING} elements around it already. Groups do not count, because they go anyway, and neither do
     * paragraphs: they are not nested in each other, and the ones made of groups would change the count of the next pass.
     */
    private static Set<Element> nestedTooDeep(Element body) {
        Set<Element> tooDeep = Collections.newSetFromMap(new IdentityHashMap<>());
        Map<Node, Integer> levels = new IdentityHashMap<>();
        body.traverse((node, depth) -> {
            Node parent = node.parent();
            if (node == body || parent == null || !(node instanceof Element element)) {
                return;
            }
            int level = levels.getOrDefault(parent, 0);
            if (!NOT_COUNTED.contains(element.normalName())) {
                // A table stays with its rows and cells and a list with its items, or it goes with them.
                boolean part = PARTS.contains(element.normalName()) && WITH_PARTS.contains(parent.normalName());
                if (part ? tooDeep.contains(parent) : level >= MAX_NESTING) {
                    tooDeep.add(element);
                } else {
                    level++;
                }
            }
            levels.put(element, level);
        });
        return tooDeep;
    }

    /** Only pre shows the line breaks of its text. The one at the very end is not seen there either. */
    private static void showNewLinesOfPreformattedText(Document dirty) {
        List<TextNode> texts = new ArrayList<>();
        Set<TextNode> last = new HashSet<>();
        dirty.traverse(new NodeVisitor() {
            private int open;
            private @Nullable TextNode latest;

            @Override
            public void head(Node node, int depth) {
                if (isPreformatted(node)) {
                    open++;
                } else if (open > 0 && node instanceof TextNode text) {
                    texts.add(text);
                    latest = text;
                }
            }

            @Override
            public void tail(Node node, int depth) {
                if (isPreformatted(node)) {
                    open--;
                    if (latest != null) {
                        last.add(latest);
                    }
                }
            }
        });
        texts.forEach(text -> showNewLines(text, last.contains(text)));
    }

    private static boolean isPreformatted(Node node) {
        return PREFORMATTED.contains(node.normalName());
    }

    private static void showNewLines(TextNode text, boolean last) {
        String[] lines = NEW_LINE.split(text.getWholeText(), -1);
        if (lines.length == 1) {
            return;
        }
        // One element in place of the text, so that the nodes after it move once and not for every line.
        Element shown = new Element("span");
        for (int i = 0; i < lines.length; i++) {
            boolean atTheEnd = last && i == lines.length - 1 && lines[i].isEmpty();
            if (i > 0 && !atTheEnd) {
                shown.appendElement("br");
            }
            shown.appendText(lines[i]);
        }
        text.replaceWith(shown);
    }

    /**
     * Taking a block away must not join its text to what is before or after it. So every run of text and inline elements in a
     * group becomes a paragraph, also inside an inline element that has a block in it. The body is treated the same when it
     * mixes text with blocks.
     */
    private static void putTextOfGroupsIntoParagraphs(Element body) {
        Set<Node> withBlock = Collections.newSetFromMap(new IdentityHashMap<>());
        Set<Node> withContent = Collections.newSetFromMap(new IdentityHashMap<>());
        body.traverse((node, depth) -> {
            if (isBlock(node)) {
                addWithParents(node, withBlock);
            }
            if (isContent(node)) {
                addWithParents(node, withContent);
            }
        });

        // Parents come before their children, and nothing is moved before all of them are known.
        Set<Node> split = new LinkedHashSet<>();
        List<Element> empty = new ArrayList<>();
        body.traverse((node, depth) -> {
            if (!(node instanceof Element element) || !withBlock.contains(element)) {
                return;
            }
            Element parent = element.parent();
            boolean inSplit = parent != null && split.contains(parent);
            if (element == body || element.nameIs(GROUP) || (inSplit && !isBlock(element))) {
                split.add(element);
            }
            if (element.nameIs(GROUP)
                    && !withContent.contains(element)
                    && parent != null
                    && !inSplit
                    && isBetweenText(element, parent)) {
                empty.add(element);
            }
        });
        split.forEach(element -> wrapRuns((Element) element, withBlock));
        // Not even a paragraph would be left between the text before and after these.
        for (Element group : empty) {
            group.empty();
            group.tagName("br");
        }
    }

    private static boolean isContent(Node node) {
        return node instanceof TextNode text
                ? !text.isBlank()
                : node.nameIs("br") || node.nameIs("img") || ALLOWED_BLOCKS.contains(node.normalName());
    }

    private static void addWithParents(Node node, Set<Node> marked) {
        for (Node next = node; next != null && marked.add(next); next = next.parent()) {
            // Whatever is marked already has marked its parents.
        }
    }

    private static void wrapRuns(Element parent, Set<Node> withBlock) {
        List<Node> children = List.copyOf(parent.childNodes());
        boolean onlyText = children.stream().noneMatch(withBlock::contains);
        parent.empty();
        List<Node> run = new ArrayList<>();
        for (Node child : children) {
            if (withBlock.contains(child)) {
                appendRun(parent, run, false);
                parent.appendChild(child);
            } else {
                run.add(child);
            }
        }
        appendRun(parent, run, onlyText && !run.isEmpty());
    }

    /** Spaces and line breaks between two blocks stay as they are; alone in a group they are an empty line. */
    private static void appendRun(Element parent, List<Node> run, boolean emptyLineToo) {
        boolean paragraph = emptyLineToo || run.stream().anyMatch(JsoupHtmlSanitizer::isVisible);
        (paragraph ? parent.appendElement("p") : parent).appendChildren(run);
        run.clear();
    }

    private static boolean isVisible(Node node) {
        return switch (node) {
            case TextNode text -> !text.isBlank();
            case Element element -> element.hasText() || element.selectFirst("img") != null;
            default -> false;
        };
    }

    private static boolean isBlock(Node node) {
        return node.nameIs(GROUP) || ALLOWED_BLOCKS.contains(node.normalName());
    }

    /** At the edge of a block there is a new line anyway, but an inline element goes on after its end. */
    private static boolean isBetweenText(Element group, Element parent) {
        if (TABLE_PARTS.contains(parent.normalName())) {
            return false;
        }
        return !isBlock(parent)
                || (hasContentBeside(group, Node::previousSibling) && hasContentBeside(group, Node::nextSibling));
    }

    private static boolean hasContentBeside(Node node, Function<Node, @Nullable Node> step) {
        Node next = step.apply(node);
        while (next instanceof TextNode text && text.isBlank()) {
            next = step.apply(next);
        }
        return next != null;
    }

    private static boolean isForeign(String address) {
        return !CONTACT.matcher(address).matches() && !isOwn(address);
    }

    private static boolean isOwn(String address) {
        try {
            String host = new URI(address).getHost();
            return host != null && OWN_HOSTS.contains(host.toLowerCase(Locale.ROOT));
        } catch (URISyntaxException e) {
            // Whatever a browser makes of it, it is not one of our addresses.
            return false;
        }
    }

    private static void keepOnly(Pattern allowed, Element element, String... attributes) {
        for (String attribute : attributes) {
            if (!allowed.matcher(element.attr(attribute)).matches()) {
                element.removeAttr(attribute);
            }
        }
    }

    private static boolean isEmpty(Element body) {
        return body.selectFirst("img") == null
                && body.wholeText().codePoints().allMatch(JsoupHtmlSanitizer::isInvisible);
    }

    /** Spaces of any kind, the one that does not break and those without a width included. */
    private static boolean isInvisible(int character) {
        return Character.isWhitespace(character)
                || Character.isSpaceChar(character)
                || Character.getType(character) == Character.FORMAT;
    }
}
