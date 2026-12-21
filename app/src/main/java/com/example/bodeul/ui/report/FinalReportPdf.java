package com.example.bodeul.ui.report;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.text.StaticLayout;
import android.text.TextPaint;

import androidx.core.content.res.ResourcesCompat;

import com.example.bodeul.R;
import com.example.bodeul.domain.model.CompanionSession;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

/** 조회 화면의 확정 항목만 A4에 옮긴다. 화면 캡처나 예약 원본, 실시간 데이터는 사용하지 않는다. */
final class FinalReportPdf {
    // 화면의 매니저 메시지는 일지가 없으면 실시간 소식으로 대체된다. 파일에는 확정 일지만 넣는다.
    record Content(String date, String hospital, String department,
                   List<GuardianReportSectionModel> sections, String journal) {
        static Content from(GuardianReportEntryCardModel model, CompanionSession session) {
            if (!model.isFinalReportReady() || model.getReportSections().isEmpty()
                    || session == null || model.getRequestId() == null
                    || !model.getRequestId().equals(session.getAppointmentRequestId())) {
                throw new IllegalArgumentException("확정된 리포트가 없습니다.");
            }
            return new Content(model.getAppointmentDateText(), model.getHospitalNameText(),
                    model.getDepartmentNameText(), model.getReportSections(),
                    GuardianFinalReportPolicy.optionalText(session.getManagerJournal()));
        }
    }

    private static final int WIDTH = 595, HEIGHT = 842, MARGIN = 42;
    private static final int CONTENT = WIDTH - 2 * MARGIN;
    private static final int LABEL_COLUMN = 114;
    private static final int BOTTOM = HEIGHT - 58;
    private final Context context;
    private final PdfDocument document;
    private final TextPaint title, heading, label, text, caption;
    private final Paint rowLine = new Paint();
    private PdfDocument.Page page;
    private int pageNumber;
    private int y;

    private FinalReportPdf(Context context, PdfDocument document) {
        this.context = context;
        this.document = document;
        Typeface bold = ResourcesCompat.getFont(context, R.font.pretendard_bold);
        Typeface medium = ResourcesCompat.getFont(context, R.font.pretendard_medium);
        title = paint(bold, 20, R.color.final_text_primary);
        heading = paint(bold, 14, R.color.final_text_accent_accessible);
        label = paint(bold, 12, R.color.final_text_secondary);
        text = paint(medium, 13, R.color.final_text_primary);
        caption = paint(medium, 10, R.color.final_text_secondary);
        rowLine.setColor(context.getColor(R.color.final_line));
    }

    static byte[] render(Context context, Content content) throws IOException {
        PdfDocument doc = new PdfDocument();
        try {
            FinalReportPdf writer = new FinalReportPdf(context, doc);
            try {
                writer.draw(content);
            } finally {
                writer.finishPage();
            }
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            doc.writeTo(output);
            return output.toByteArray();
        } finally {
            doc.close();
        }
    }

    private void draw(Content content) throws IOException {
        nextPage();
        paragraph(content.date(), label, 0);
        String hospital = content.hospital();
        String department = content.department();
        if (present(hospital) || present(department)) {
            section(context.getString(R.string.guardian_final_report_visit_summary));
            field(context.getString(R.string.guardian_final_report_hospital_label), hospital);
            field(context.getString(R.string.guardian_final_report_department_label), department);
        }
        for (GuardianReportSectionModel group : content.sections()) {
            section(group.getTitleText());
            for (GuardianReportLineItem line : group.getLines()) {
                field(line.getLabelText(), line.getValueText());
            }
        }
        if (present(content.journal())) {
            section(context.getString(R.string.guardian_final_report_manager_message));
            paragraph(content.journal(), text, 0);
        }
    }

    private void section(String value) throws IOException {
        if (BOTTOM - y < 74) nextPage();
        y += 14;
        page.getCanvas().drawRoundRect(MARGIN, y + 2, MARGIN + 3, y + 15, 1.5f, 1.5f, heading);
        page.getCanvas().drawText(value, MARGIN + 10, y + 14, heading);
        y += 29;
    }

    private void field(String name, String value) throws IOException {
        if (!present(value)) return;
        if (BOTTOM - y < 31) nextPage();
        int column = LABEL_COLUMN;
        if (label.measureText(name) > column - 12) {
            paragraph(name, label, 0);
            column = 0;
        } else {
            page.getCanvas().drawText(name, MARGIN, y + 13, label);
        }
        paragraph(value, text, column);
        page.getCanvas().drawRect(MARGIN, y, WIDTH - MARGIN, y + 1, rowLine);
        y += 9;
    }

    private void paragraph(String value, TextPaint style, int offset) throws IOException {
        if (!present(value)) return;
        int width = CONTENT - offset;
        StaticLayout layout = wrap(value, style, width);
        int first = 0;
        while (first < layout.getLineCount()) {
            int top = layout.getLineTop(first);
            int end = first;
            while (end < layout.getLineCount() && y + layout.getLineBottom(end) - top <= BOTTOM) end++;
            if (end == first) {
                nextPage();
                continue;
            }
            // 잘린 문장이 PDF의 보이지 않는 텍스트로 중복되지 않게 이 쪽의 줄만 그린다.
            String part = value.substring(layout.getLineStart(first), layout.getLineEnd(end - 1));
            Canvas canvas = page.getCanvas();
            canvas.save();
            canvas.translate(MARGIN + offset, y);
            wrap(part, style, width).draw(canvas);
            canvas.restore();
            y += layout.getLineBottom(end - 1) - top;
            first = end;
            if (first < layout.getLineCount()) nextPage();
        }
        y += 7;
    }

    private static StaticLayout wrap(String value, TextPaint paint, int width) {
        return StaticLayout.Builder.obtain(value, 0, value.length(), paint, width)
                .setLineSpacing(4f, 1f)
                .setIncludePad(true)
                .build();
    }

    private void nextPage() throws IOException {
        finishPage();
        if (++pageNumber > 32) throw new IOException("리포트가 너무 깁니다.");
        page = document.startPage(new PdfDocument.PageInfo.Builder(WIDTH, HEIGHT, pageNumber).create());
        Canvas canvas = page.getCanvas();
        canvas.drawColor(context.getColor(R.color.final_surface));
        canvas.drawText(context.getString(R.string.final_report_title), MARGIN, 58, title);
        String brand = context.getString(R.string.app_name);
        canvas.drawText(brand, WIDTH - MARGIN - heading.measureText(brand), 58, heading);
        canvas.drawRect(MARGIN, 73, WIDTH - MARGIN, 74, heading);
        String number = context.getString(R.string.final_report_pdf_page, pageNumber);
        canvas.drawText(number, WIDTH - MARGIN - caption.measureText(number), HEIGHT - 30, caption);
        y = 88;
    }

    private void finishPage() {
        if (page != null) {
            document.finishPage(page);
            page = null;
        }
    }

    private TextPaint paint(Typeface face, int size, int color) {
        TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        paint.setTypeface(face);
        paint.setTextSize(size);
        paint.setColor(context.getColor(color));
        return paint;
    }

    private static boolean present(String value) {
        return value != null && !value.trim().isEmpty();
    }
}
