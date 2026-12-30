package cn.edu.swust.mc.skin.plugins.activity;

import cn.edu.swust.mc.skin.Web;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * DOCX 模板渲染与打包。模板是普通 .docx，正文使用 {{name}} 等占位符，
 * 参与者名单写在第一个表格中（每行两人：姓名/专业班级/学号 | 空列 | 姓名/专业班级/学号）。
 */
final class ProofService {
    private static final String W_NS = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final String XML_NS = "http://www.w3.org/XML/1998/namespace";
    private static final Pattern LEGACY_DATE_PATTERN = Pattern.compile(
            "(于?)\\s*\\{\\{\\s*活动年份\\s*\\}\\}\\s*年\\s*\\{\\{\\s*活动月份\\s*\\}\\}\\s*月\\s*\\{\\{\\s*活动日期\\s*\\}\\}\\s*日");

    record Paragraph(int index, String text) {
    }

    static void validateTemplate(byte[] bytes) throws IOException {
        if (bytes == null || bytes.length < 4 || bytes[0] != 'P' || bytes[1] != 'K') {
            throw Web.badRequest("模板必须是 .docx 文件");
        }
        boolean document = false;
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                if ("word/document.xml".equals(entry.getName())) {
                    document = true;
                    break;
                }
            }
        } catch (ZipException e) {
            throw Web.badRequest("模板不是有效的 DOCX 文件");
        }
        if (!document) throw Web.badRequest("模板中缺少 word/document.xml，请上传 Word 文档");
    }

    static List<Paragraph> paragraphs(byte[] template) throws IOException {
        Document document = parse(documentXml(template));
        List<String> texts = editableTexts(document);
        List<Paragraph> result = new ArrayList<>();
        for (int i = 0; i < texts.size(); i++) {
            if (!texts.get(i).isBlank()) result.add(new Paragraph(i, texts.get(i)));
        }
        return result;
    }

    /** 将 DOCX 正文与表格转换成简化 HTML，用于浏览器内的文件预览页。 */
    static String previewHtml(byte[] docx) throws IOException {
        Document document = parse(documentXml(docx));
        NodeList bodies = document.getElementsByTagNameNS(W_NS, "body");
        if (bodies.getLength() == 0 || !(bodies.item(0) instanceof Element body)) return "";
        StringBuilder html = new StringBuilder();
        NodeList children = body.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (!(node instanceof Element element)) continue;
            if ("p".equals(element.getLocalName())) {
                String text = paragraphText(element);
                String align = paragraphAlign(element);
                String alignClass = "center".equals(align) ? " align-center"
                        : "right".equals(align) ? " align-right"
                        : ("both".equals(align) || "distribute".equals(align)) ? " align-justify" : "";
                if (text.isBlank()) html.append("<p class=\"is-empty").append(alignClass).append("\">&nbsp;</p>");
                else html.append("<p class=\"").append(alignClass.isBlank() ? "align-left" : alignClass.trim())
                        .append("\">").append(escapeHtml(text)).append("</p>");
            } else if ("tbl".equals(element.getLocalName())) {
                appendTableHtml(html, element);
            }
        }
        return html.toString();
    }

    private static String paragraphAlign(Element paragraph) {
        Element pPr = firstChild(paragraph, "pPr");
        if (pPr == null) return "";
        Element jc = firstChild(pPr, "jc");
        return jc == null ? "" : jc.getAttributeNS(W_NS, "val");
    }

    private static void appendTableHtml(StringBuilder html, Element table) {
        html.append("<table class=\"doc-table\"><tbody>");
        NodeList rows = table.getElementsByTagNameNS(W_NS, "tr");
        for (int i = 0; i < rows.getLength(); i++) {
            if (!(rows.item(i) instanceof Element row)) continue;
            html.append("<tr>");
            NodeList cells = row.getElementsByTagNameNS(W_NS, "tc");
            for (int j = 0; j < cells.getLength(); j++) {
                if (!(cells.item(j) instanceof Element cell)) continue;
                html.append("<td>");
                NodeList paragraphs = cell.getElementsByTagNameNS(W_NS, "p");
                for (int k = 0; k < paragraphs.getLength(); k++) {
                    if (k > 0) html.append("<br>");
                    if (paragraphs.item(k) instanceof Element paragraph) {
                        html.append(escapeHtml(paragraphText(paragraph)));
                    }
                }
                html.append("</td>");
            }
            html.append("</tr>");
        }
        html.append("</tbody></table>");
    }

    private static String paragraphText(Element paragraph) {
        NodeList texts = paragraph.getElementsByTagNameNS(W_NS, "t");
        StringBuilder value = new StringBuilder();
        for (int i = 0; i < texts.getLength(); i++) value.append(texts.item(i).getTextContent());
        return value.toString();
    }

    private static String escapeHtml(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    /** 在线编辑：按段落序号替换正文文字，保留段落与首个文本片段的格式。 */
    static byte[] updateParagraphs(byte[] template, Map<Integer, String> texts) throws IOException {
        if (texts == null || texts.isEmpty()) return template;
        Map<String, byte[]> entries = unzip(template);
        byte[] xml = entries.get("word/document.xml");
        if (xml == null) throw Web.badRequest("模板中缺少 word/document.xml");
        Document document = parse(xml);
        List<Element> targets = editableParagraphs(document);
        for (Map.Entry<Integer, String> entry : texts.entrySet()) {
            int index = entry.getKey();
            if (index < 0 || index >= targets.size()) continue;
            setParagraphText(targets.get(index), entry.getValue() == null ? "" : entry.getValue());
        }
        entries.put("word/document.xml", serialize(document).getBytes(StandardCharsets.UTF_8));
        return zip(entries);
    }

    /** 渲染团体证明：替换正文占位符，并用参与者名单重建表格数据行。 */
    static byte[] renderGroup(byte[] template, Map<String, String> values, List<Map<String, String>> participants)
            throws IOException {
        Map<String, byte[]> entries = unzip(template);
        byte[] documentBytes = entries.get("word/document.xml");
        if (documentBytes == null) throw Web.badRequest("模板中缺少 word/document.xml");
        Document document = parse(documentBytes);
        if (participants != null) fillTable(document, participants);
        replaceTextInDocument(document, values);
        entries.put("word/document.xml", serialize(document).getBytes(StandardCharsets.UTF_8));
        for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
            String name = entry.getKey();
            if ("word/document.xml".equals(name) || !name.endsWith(".xml") || !name.startsWith("word/")) continue;
            String text = new String(entry.getValue(), StandardCharsets.UTF_8);
            if (!text.contains("{{")) continue;
            entry.setValue(replaceInXml(text, values).getBytes(StandardCharsets.UTF_8));
        }
        return zip(entries);
    }

    static byte[] render(byte[] template, Map<String, String> values) throws IOException {
        return renderGroup(template, values, null);
    }

    static byte[] zip(Map<String, byte[]> files) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            for (Map.Entry<String, byte[]> entry : files.entrySet()) {
                ZipEntry item = new ZipEntry(entry.getKey());
                zip.putNextEntry(item);
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }

    // ---------------------------------------------------------------- 表格

    private static final int CELLS = 7;

    private static void fillTable(Document document, List<Map<String, String>> participants) {
        NodeList tables = document.getElementsByTagNameNS(W_NS, "tbl");
        if (tables.getLength() == 0) return;
        Element table = (Element) tables.item(0);
        List<Element> rows = directChildren(table, "tr");
        if (rows.size() < 2) return;
        Element templateRow = (Element) rows.get(1).cloneNode(true);
        for (int i = 1; i < rows.size(); i++) table.removeChild(rows.get(i));
        for (int i = 0; i < participants.size(); i += 2) {
            Element row = (Element) templateRow.cloneNode(true);
            List<Element> cells = directChildren(row, "tc");
            fillCell(cells, 0, participants.get(i).getOrDefault("name", ""));
            fillCell(cells, 1, stripClassSuffix(participants.get(i).getOrDefault("className", "")));
            fillCell(cells, 2, participants.get(i).getOrDefault("studentNo", ""));
            fillCell(cells, 3, "");
            if (i + 1 < participants.size()) {
                fillCell(cells, 4, participants.get(i + 1).getOrDefault("name", ""));
                fillCell(cells, 5, stripClassSuffix(participants.get(i + 1).getOrDefault("className", "")));
                fillCell(cells, 6, participants.get(i + 1).getOrDefault("studentNo", ""));
            } else {
                fillCell(cells, 4, "");
                fillCell(cells, 5, "");
                fillCell(cells, 6, "");
            }
            table.appendChild(row);
        }
        applyTableFont(table);
    }

    /** 表格中班级统一去除末尾的“班”字。 */
    private static String stripClassSuffix(String value) {
        String text = value == null ? "" : value.trim();
        return text.replaceFirst("\\s*班$", "").trim();
    }

    /** 附录表格统一使用宋体五号（10.5pt = 21 半磅）。 */
    private static void applyTableFont(Element table) {
        NodeList runs = table.getElementsByTagNameNS(W_NS, "r");
        for (int i = 0; i < runs.getLength(); i++) {
            if (!(runs.item(i) instanceof Element run)) continue;
            Element rPr = firstChild(run, "rPr");
            if (rPr == null) {
                rPr = run.getOwnerDocument().createElementNS(W_NS, "w:rPr");
                run.insertBefore(rPr, run.getFirstChild());
            }
            Element rFonts = firstChild(rPr, "rFonts");
            if (rFonts == null) {
                rFonts = run.getOwnerDocument().createElementNS(W_NS, "w:rFonts");
                rPr.insertBefore(rFonts, rPr.getFirstChild());
            }
            rFonts.setAttributeNS(W_NS, "w:ascii", "宋体");
            rFonts.setAttributeNS(W_NS, "w:hAnsi", "宋体");
            rFonts.setAttributeNS(W_NS, "w:eastAsia", "宋体");
            rFonts.setAttributeNS(W_NS, "w:cs", "宋体");
            setHalfPoints(rPr, "sz");
            setHalfPoints(rPr, "szCs");
        }
    }

    private static void setHalfPoints(Element rPr, String localName) {
        Element size = firstChild(rPr, localName);
        if (size == null) {
            size = rPr.getOwnerDocument().createElementNS(W_NS, "w:" + localName);
            rPr.appendChild(size);
        }
        size.setAttributeNS(W_NS, "w:val", "21");
    }

    private static Element firstChild(Element parent, String localName) {
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element && localName.equals(element.getLocalName())) return element;
        }
        return null;
    }

    private static void fillCell(List<Element> cells, int index, String text) {
        if (index >= cells.size()) return;
        List<Element> paragraphs = directChildren(cells.get(index), "p");
        if (paragraphs.isEmpty()) return;
        setParagraphText(paragraphs.get(0), text);
        for (int i = 1; i < paragraphs.size(); i++) setParagraphText(paragraphs.get(i), "");
    }

    private static void setParagraphText(Element paragraph, String text) {
        NodeList texts = paragraph.getElementsByTagNameNS(W_NS, "t");
        if (texts.getLength() == 0) {
            if (text == null || text.isEmpty()) return;
            Document document = paragraph.getOwnerDocument();
            Element run = document.createElementNS(W_NS, "w:r");
            Element node = document.createElementNS(W_NS, "w:t");
            node.setAttributeNS(XML_NS, "xml:space", "preserve");
            node.setTextContent(text);
            run.appendChild(node);
            paragraph.appendChild(run);
            return;
        }
        for (int i = 0; i < texts.getLength(); i++) {
            Node node = texts.item(i);
            node.setTextContent(i == 0 ? (text == null ? "" : text) : "");
            if (i == 0 && node instanceof Element element) {
                element.setAttributeNS(XML_NS, "xml:space", "preserve");
            }
        }
    }

    private static List<Element> directChildren(Element parent, String localName) {
        List<Element> result = new ArrayList<>();
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (node instanceof Element element && localName.equals(element.getLocalName())) result.add(element);
        }
        return result;
    }

    // ---------------------------------------------------------------- 文本

    private static void replaceTextInDocument(Document document, Map<String, String> values) {
        NodeList paragraphs = document.getElementsByTagNameNS(W_NS, "p");
        List<Element> signatureParagraphs = new ArrayList<>();
        for (int i = 0; i < paragraphs.getLength(); i++) {
            Element paragraph = (Element) paragraphs.item(i);
            NodeList texts = paragraph.getElementsByTagNameNS(W_NS, "t");
            if (texts.getLength() == 0) continue;
            StringBuilder raw = new StringBuilder();
            for (int j = 0; j < texts.getLength(); j++) raw.append(texts.item(j).getTextContent());
            String rawText = raw.toString();
            if (rawText.indexOf("{{") < 0) continue;
            String withDate = replaceLegacyDateExpression(rawText, values);
            String output = replace(withDate, values);
            boolean signature = rawText.contains("{{签发单位}}") || rawText.contains("{{issuer}}")
                    || rawText.contains("{{issueDate}}") || rawText.contains("{{签发日期}}");
            if (signature) {
                output = output.replace("\r\n", "\n").replace('\r', '\n').trim();
                setParagraphMultiLine(paragraph, output);
                centerParagraph(paragraph);
                signatureParagraphs.add(paragraph);
            } else {
                setParagraphText(paragraph, output);
            }
        }
        wrapSignatureBlock(signatureParagraphs);
    }

    /** 将模板中的“于{{活动年份}}年{{活动月份}}月{{活动日期}}日”整体替换为当前选择的日期文本。 */
    private static String replaceLegacyDateExpression(String text, Map<String, String> values) {
        String dateText = values.getOrDefault("活动日期文本", "");
        if (dateText.isEmpty()) return text;
        Matcher matcher = LEGACY_DATE_PATTERN.matcher(text);
        StringBuffer buffer = new StringBuffer();
        while (matcher.find()) {
            String prefix = matcher.group(1);
            matcher.appendReplacement(buffer, Matcher.quoteReplacement(prefix + dateText));
        }
        matcher.appendTail(buffer);
        return buffer.toString();
    }

    /**
     * 将签发单位与签发日期段落放入一个无边框、自动宽度、整体右对齐的表格中，
     * 表格内各行居中对齐，从而形成“整体右对齐、相对最长行居中”的签章块。
     */
    private static void wrapSignatureBlock(List<Element> paragraphs) {
        if (paragraphs == null || paragraphs.isEmpty()) return;
        Element first = paragraphs.get(0);
        Node parentNode = first.getParentNode();
        if (!(parentNode instanceof Element parent) || !"body".equals(parent.getLocalName())) return;
        for (Element paragraph : paragraphs) {
            if (paragraph.getParentNode() != parent) return;
        }
        Document document = first.getOwnerDocument();
        int blockWidth = signatureBlockWidth(paragraphs);
        Element table = document.createElementNS(W_NS, "w:tbl");
        Element tblPr = document.createElementNS(W_NS, "w:tblPr");
        Element tblW = document.createElementNS(W_NS, "w:tblW");
        tblW.setAttributeNS(W_NS, "w:w", String.valueOf(blockWidth));
        tblW.setAttributeNS(W_NS, "w:type", "dxa");
        tblPr.appendChild(tblW);
        Element jc = document.createElementNS(W_NS, "w:jc");
        jc.setAttributeNS(W_NS, "w:val", "right");
        tblPr.appendChild(jc);
        Element borders = document.createElementNS(W_NS, "w:tblBorders");
        for (String side : List.of("top", "left", "bottom", "right", "insideH", "insideV")) {
            Element border = document.createElementNS(W_NS, "w:" + side);
            border.setAttributeNS(W_NS, "w:val", "nil");
            borders.appendChild(border);
        }
        tblPr.appendChild(borders);
        Element cellMar = document.createElementNS(W_NS, "w:tblCellMar");
        for (String side : List.of("top", "left", "bottom", "right")) {
            Element margin = document.createElementNS(W_NS, "w:" + side);
            margin.setAttributeNS(W_NS, "w:w", "0");
            margin.setAttributeNS(W_NS, "w:type", "dxa");
            cellMar.appendChild(margin);
        }
        tblPr.appendChild(cellMar);
        Element layout = document.createElementNS(W_NS, "w:tblLayout");
        layout.setAttributeNS(W_NS, "w:type", "fixed");
        tblPr.appendChild(layout);
        table.appendChild(tblPr);
        Element grid = document.createElementNS(W_NS, "w:tblGrid");
        Element gridCol = document.createElementNS(W_NS, "w:gridCol");
        gridCol.setAttributeNS(W_NS, "w:w", String.valueOf(blockWidth));
        grid.appendChild(gridCol);
        table.appendChild(grid);
        Element tr = document.createElementNS(W_NS, "w:tr");
        Element tc = document.createElementNS(W_NS, "w:tc");
        Element tcPr = document.createElementNS(W_NS, "w:tcPr");
        Element tcW = document.createElementNS(W_NS, "w:tcW");
        tcW.setAttributeNS(W_NS, "w:w", String.valueOf(blockWidth));
        tcW.setAttributeNS(W_NS, "w:type", "dxa");
        tcPr.appendChild(tcW);
        tc.appendChild(tcPr);
        Node anchor = first.getPreviousSibling();
        for (Element paragraph : new ArrayList<>(paragraphs)) {
            removeParagraphIndent(paragraph);
            centerParagraph(paragraph);
            parent.removeChild(paragraph);
            tc.appendChild(paragraph);
        }
        tr.appendChild(tc);
        table.appendChild(tr);
        if (anchor != null) parent.insertBefore(table, anchor.getNextSibling());
        else parent.insertBefore(table, parent.getFirstChild());
    }

    /** 按签章各行的字体大小和字符宽度估算最长行宽度，作为右对齐签章块的固定宽度。 */
    private static int signatureBlockWidth(List<Element> paragraphs) {
        int maxWidth = 0;
        for (Element paragraph : paragraphs) {
            int fontSize = paragraphFontSize(paragraph);
            List<String> lines = new ArrayList<>();
            StringBuilder current = new StringBuilder();
            collectParagraphLines(paragraph, current, lines);
            lines.add(current.toString());
            for (String line : lines) {
                String text = line == null ? "" : line;
                int units = 0;
                for (int i = 0; i < text.length(); i++) {
                    char ch = text.charAt(i);
                    units += ch <= 0xFF ? 1 : 2;
                }
                int width = units * fontSize * 5 + 40;
                if (width > maxWidth) maxWidth = width;
            }
        }
        return Math.max(maxWidth, 900);
    }

    private static int paragraphFontSize(Element paragraph) {
        NodeList runs = paragraph.getElementsByTagNameNS(W_NS, "r");
        for (int i = 0; i < runs.getLength(); i++) {
            if (!(runs.item(i) instanceof Element run)) continue;
            Element rPr = firstChild(run, "rPr");
            if (rPr == null) continue;
            Element sz = firstChild(rPr, "sz");
            if (sz == null) continue;
            try {
                return Integer.parseInt(sz.getAttributeNS(W_NS, "val"));
            } catch (Exception ignored) {
            }
        }
        Element pPr = firstChild(paragraph, "pPr");
        if (pPr != null) {
            Element rPr = firstChild(pPr, "rPr");
            if (rPr != null) {
                Element sz = firstChild(rPr, "sz");
                if (sz != null) {
                    try {
                        return Integer.parseInt(sz.getAttributeNS(W_NS, "val"));
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        return 28;
    }

    private static void collectParagraphLines(Node node, StringBuilder current, List<String> lines) {
        for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element element) {
                String name = element.getLocalName();
                if ("br".equals(name)) {
                    lines.add(current.toString());
                    current.setLength(0);
                } else if ("t".equals(name)) {
                    current.append(element.getTextContent());
                } else {
                    collectParagraphLines(element, current, lines);
                }
            }
        }
    }

    private static void removeParagraphIndent(Element paragraph) {
        Element pPr = firstChild(paragraph, "pPr");
        if (pPr == null) return;
        Element indent = firstChild(pPr, "ind");
        if (indent != null) pPr.removeChild(indent);
    }

    private static void centerParagraph(Element paragraph) {
        Element pPr = firstChild(paragraph, "pPr");
        if (pPr == null) {
            pPr = paragraph.getOwnerDocument().createElementNS(W_NS, "w:pPr");
            paragraph.insertBefore(pPr, paragraph.getFirstChild());
        }
        Element jc = firstChild(pPr, "jc");
        if (jc == null) {
            jc = paragraph.getOwnerDocument().createElementNS(W_NS, "w:jc");
            pPr.appendChild(jc);
        }
        jc.setAttributeNS(W_NS, "w:val", "center");
    }

    /** 支持把包含换行的文本写入同一段落（用 w:br 分隔并继承首个 run 的字体格式）。 */
    private static void setParagraphMultiLine(Element paragraph, String text) {
        String normalized = text == null ? "" : text.replace("\r\n", "\n").replace('\r', '\n');
        if (!normalized.contains("\n")) {
            setParagraphText(paragraph, normalized);
            return;
        }
        Element sourceRun = null;
        NodeList runs = paragraph.getElementsByTagNameNS(W_NS, "r");
        if (runs.getLength() > 0 && runs.item(0) instanceof Element run) sourceRun = run;
        Element rPr = sourceRun == null ? null : firstChild(sourceRun, "rPr");
        List<Node> remove = new ArrayList<>();
        for (Node child = paragraph.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element element && "pPr".equals(element.getLocalName())) continue;
            remove.add(child);
        }
        for (Node child : remove) paragraph.removeChild(child);
        Element run = paragraph.getOwnerDocument().createElementNS(W_NS, "w:r");
        if (rPr != null) run.appendChild(rPr.cloneNode(true));
        String[] lines = normalized.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) run.appendChild(paragraph.getOwnerDocument().createElementNS(W_NS, "w:br"));
            Element node = paragraph.getOwnerDocument().createElementNS(W_NS, "w:t");
            node.setAttributeNS(XML_NS, "xml:space", "preserve");
            node.setTextContent(lines[i]);
            run.appendChild(node);
        }
        paragraph.appendChild(run);
    }

    private static String replace(String text, Map<String, String> values) {
        String result = text;
        for (Map.Entry<String, String> entry : values.entrySet()) {
            result = result.replace("{{" + entry.getKey() + "}}", entry.getValue() == null ? "" : entry.getValue());
        }
        return result;
    }

    private static List<Element> editableParagraphs(Document document) {
        List<Element> result = new ArrayList<>();
        NodeList paragraphs = document.getElementsByTagNameNS(W_NS, "p");
        for (int i = 0; i < paragraphs.getLength(); i++) {
            Element paragraph = (Element) paragraphs.item(i);
            if (!insideTable(paragraph)) result.add(paragraph);
        }
        return result;
    }

    private static List<String> editableTexts(Document document) {
        List<String> result = new ArrayList<>();
        for (Element paragraph : editableParagraphs(document)) {
            NodeList texts = paragraph.getElementsByTagNameNS(W_NS, "t");
            StringBuilder value = new StringBuilder();
            for (int i = 0; i < texts.getLength(); i++) value.append(texts.item(i).getTextContent());
            result.add(value.toString());
        }
        return result;
    }

    private static boolean insideTable(Node node) {
        Node current = node.getParentNode();
        while (current != null) {
            if (current instanceof Element element && "tbl".equals(element.getLocalName())) return true;
            current = current.getParentNode();
        }
        return false;
    }

    private static String replaceInXml(String xml, Map<String, String> values) {
        try {
            Document document = parse(xml.getBytes(StandardCharsets.UTF_8));
            replaceTextInDocument(document, values);
            return serialize(document);
        } catch (Exception e) {
            throw new IllegalArgumentException("模板内容解析失败：" + e.getMessage(), e);
        }
    }

    // ---------------------------------------------------------------- XML / ZIP

    private static Document parse(byte[] xml) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            try {
                factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            } catch (Exception ignored) {
            }
            return factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml));
        } catch (Exception e) {
            throw new IllegalArgumentException("模板内容解析失败：" + e.getMessage(), e);
        }
    }

    private static String serialize(Document document) {
        try {
            Transformer transformer = TransformerFactory.newInstance().newTransformer();
            transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
            transformer.setOutputProperty(OutputKeys.INDENT, "no");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            transformer.transform(new DOMSource(document), new StreamResult(out));
            return out.toString(StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalArgumentException("模板内容写入失败：" + e.getMessage(), e);
        }
    }

    private static byte[] documentXml(byte[] template) throws IOException {
        byte[] xml = unzip(template).get("word/document.xml");
        if (xml == null) throw Web.badRequest("模板中缺少 word/document.xml");
        return xml;
    }

    private static Map<String, byte[]> unzip(byte[] bytes) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                entries.put(entry.getName(), in.readAllBytes());
            }
        }
        return entries;
    }
}
