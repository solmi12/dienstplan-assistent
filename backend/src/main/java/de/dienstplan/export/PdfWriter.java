package de.dienstplan.export;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;

/**
 * The plan as PDF, A4 landscape: title, one table (name, group, station, the days, Soll / Saldo VM / Ist / Saldo;
 * header repeated on every page, weekends shaded, days outside "Aktiv ab/bis" grey), then the legend. Pure.
 */
final class PdfWriter {

    private static final Color WEEKEND = new Color(0xE6, 0xE6, 0xE6);
    private static final Color OUTSIDE = new Color(0xB4, 0xB4, 0xB4);
    private static final Color HEAD = new Color(0xD9, 0xE2, 0xEC);

    private PdfWriter() {
    }

    static byte[] write(PlanSheet plan) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4.rotate(), 18, 18, 18, 18);
        com.lowagie.text.pdf.PdfWriter.getInstance(doc, out);
        doc.addTitle(plan.title());
        doc.open();

        Font title = new Font(Font.HELVETICA, 13, Font.BOLD);
        Font small = new Font(Font.HELVETICA, 7);
        Font cellFont = new Font(Font.HELVETICA, 6);
        Font bold = new Font(Font.HELVETICA, 6, Font.BOLD);
        doc.add(new Paragraph(plan.title(), title));
        Paragraph sub = new Paragraph(plan.subtitle(), small);
        sub.setSpacingAfter(6);
        doc.add(sub);

        int days = plan.days().size();
        List<Float> widths = new ArrayList<>(List.of(80f, 38f, 24f));
        for (int i = 0; i < days; i++) {
            widths.add(16f);
        }
        for (int i = 0; i < 4; i++) {
            widths.add(26f);
        }
        float[] w = new float[widths.size()];
        for (int i = 0; i < w.length; i++) {
            w[i] = widths.get(i);
        }
        PdfPTable table = new PdfPTable(w);
        table.setWidthPercentage(100);
        table.setHeaderRows(2);

        String[] head = {"Name", "Gruppe", "Station"};
        for (String h : head) {
            table.addCell(cell(h, bold, HEAD, Element.ALIGN_LEFT));
        }
        for (var d : plan.days()) {
            table.addCell(cell(String.valueOf(d.getDayOfMonth()), bold, PlanSheet.weekend(d) ? WEEKEND : HEAD, Element.ALIGN_CENTER));
        }
        for (String h : new String[] {"Soll", "Saldo VM", "Ist", "Saldo"}) {
            table.addCell(cell(h, bold, HEAD, Element.ALIGN_CENTER));
        }
        for (int i = 0; i < 3; i++) {
            table.addCell(cell("", bold, HEAD, Element.ALIGN_LEFT));
        }
        for (var d : plan.days()) {
            table.addCell(cell(PlanSheet.weekday(d), bold, PlanSheet.weekend(d) ? WEEKEND : HEAD, Element.ALIGN_CENTER));
        }
        for (int i = 0; i < 4; i++) {
            table.addCell(cell("", bold, HEAD, Element.ALIGN_LEFT));
        }

        for (PlanSheet.Row p : plan.rows()) {
            table.addCell(cell(p.name(), cellFont, null, Element.ALIGN_LEFT));
            table.addCell(cell(p.group(), cellFont, null, Element.ALIGN_LEFT));
            table.addCell(cell(p.station(), cellFont, null, Element.ALIGN_CENTER));
            for (int i = 0; i < days; i++) {
                Color bg = p.outside().get(i) ? OUTSIDE : PlanSheet.weekend(plan.days().get(i)) ? WEEKEND : null;
                table.addCell(cell(p.cells().get(i), cellFont, bg, Element.ALIGN_CENTER));
            }
            table.addCell(cell(PlanSheet.number(p.soll()), cellFont, null, Element.ALIGN_RIGHT));
            table.addCell(cell(PlanSheet.number(p.saldoVm()), cellFont, null, Element.ALIGN_RIGHT));
            table.addCell(cell(PlanSheet.number(p.ist()), cellFont, null, Element.ALIGN_RIGHT));
            table.addCell(cell(PlanSheet.number(p.saldo()), cellFont, null, Element.ALIGN_RIGHT));
        }
        doc.add(table);

        if (!plan.legend().isEmpty()) {
            PdfPTable legend = new PdfPTable(new float[] {40f, 180f, 90f, 50f});
            legend.setHorizontalAlignment(Element.ALIGN_LEFT);
            legend.setTotalWidth(360f);
            legend.setLockedWidth(true);
            legend.setSpacingBefore(10);
            legend.setHeaderRows(2);
            legend.setKeepTogether(true); // heading and lines on one page: moves to the next page as a whole
            PdfPCell heading = new PdfPCell(new Phrase("Legende", new Font(Font.HELVETICA, 9, Font.BOLD)));
            heading.setColspan(4);
            heading.setBorder(PdfPCell.NO_BORDER);
            heading.setPaddingBottom(3);
            legend.addCell(heading);
            for (String h : new String[] {"Code", "Bezeichnung", "Zeiten", "Bezahlte Stunden"}) {
                legend.addCell(cell(h, bold, HEAD, Element.ALIGN_LEFT));
            }
            for (PlanSheet.LegendLine line : plan.legend()) {
                legend.addCell(cell(line.code(), cellFont, null, Element.ALIGN_LEFT));
                legend.addCell(cell(line.label(), cellFont, null, Element.ALIGN_LEFT));
                legend.addCell(cell(line.times(), cellFont, null, Element.ALIGN_LEFT));
                legend.addCell(cell(line.hours(), cellFont, null, Element.ALIGN_RIGHT));
            }
            doc.add(legend);
        }
        doc.close();
        return out.toByteArray();
    }

    private static PdfPCell cell(String text, Font font, Color background, int align) {
        PdfPCell c = new PdfPCell(new Phrase(text, font));
        c.setHorizontalAlignment(align);
        c.setVerticalAlignment(Element.ALIGN_MIDDLE);
        c.setPadding(1.5f);
        c.setBorderWidth(0.3f);
        if (background != null) {
            c.setBackgroundColor(background);
        }
        return c;
    }
}
