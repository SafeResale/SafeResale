import docx
from docx.shared import Pt, RGBColor
from docx.oxml import parse_xml
from docx.oxml.ns import nsdecls

TARGET_PATH = r"C:\Users\irahu\CrossDevice\Rahul's A35 (2)\storage\Android\media\com.whatsapp\WhatsApp\Media\WhatsApp Documents\SafeResale_Project_Work_Diary.docx"
BACKUP_PATH = r"c:\Users\irahu\Rahul's Projects\SafeResale\docs\SafeResale_Project_Work_Diary_backup.docx"

def update_diary(doc_path: str, save_path: str):
    doc = docx.Document(doc_path)

    # 1. Update Header metadata paragraph (P2)
    p2 = doc.paragraphs[2]
    print("Previous P2 text:", p2.text)
    p2.text = "Period: 20 Jul 2026 - 06 Nov 2026   |   Working days: Mon-Thu   |   64 days x 4 hours  = 256 hours logged"
    if p2.runs:
        p2.runs[0].font.name = "Calibri"
        p2.runs[0].font.size = Pt(10)
    print("Updated P2 text:", p2.text)

    # 2. Spacing paragraph before Week 16
    p33 = doc.paragraphs[33]
    p33.paragraph_format.space_before = None
    p33.paragraph_format.space_after = Pt(2)

    # 3. Add Week 16 Heading
    p_week16 = doc.add_paragraph()
    p_week16.paragraph_format.space_before = Pt(10)
    p_week16.paragraph_format.space_after = Pt(4)
    r_week16 = p_week16.add_run("Week 16  -  02 Nov 2026 to 05 Nov 2026  |  GitHub Feature Integration, Cloud Deployment & Bug Fixes")
    r_week16.bold = True
    r_week16.font.name = "Calibri"
    r_week16.font.size = Pt(13)
    r_week16.font.color.rgb = RGBColor(0x1F, 0x4E, 0x79)

    # 4. Table data for Week 16
    headers = ["Date / Day", "Hours Worked", "Work Summary", "Learnings / Outcomes", "Blockers / Risks", "Skills Used"]
    rows_data = [
        [
            "Monday, 02 Nov 2026",
            "4 Hours",
            "Integrated and validated the Parivahan Vehicle RC Verification pipeline and Google Gemini AI vehicle evaluation (/listings/vehicle-rc-lookup). Auto-populated registration data (maker, model, fitness valid date, expired insurance detection, owner serial, and RTO location) into NewCheckScreen.kt. Implemented field inspector recommendations for older and multi-owner vehicles, with automated brand/model cross-validation to detect misrepresentation.",
            "Combining government Parivahan RTO registry lookup with LLM evaluation provides instant vehicle history transparency and detects odometer/category tampering before listing publication. Inspector suggestion flags provide clear buyer protection.",
            "Parivahan API returns non-uniform vehicle class strings ('2WN', 'M-CYCLE/SCOOTER', 'MOTOR CAR'); built regex normalization to prevent false category mismatch hard-stops in the decision engine.",
            "Python/FastAPI, Google Gemini API, Parivahan RTO API, Android Jetpack Compose, Kotlin Coroutines, RegEx data normalization"
        ],
        [
            "Tuesday, 03 Nov 2026",
            "4 Hours",
            "Implemented and stabilized the SafePay In-Chat Escrow payment and dispute resolution workflow. Wired Razorpay order creation, payment signature verification callbacks, and transaction status synchronization (held -> in dispute -> released / refunded) across ChatThreadScreen.kt and backend/app/api/escrow.py. Added buyer inspection booking and admin evidence override controls.",
            "Embedding financial escrow directly within buyer-seller messaging eliminates off-platform scams and aligns payout release with physical inspection milestones and verification reports.",
            "Concurrent status transitions between buyer payment confirmation and dispute submission; resolved with atomic database updates and comprehensive audit logging.",
            "Razorpay Gateway API, Escrow smart state machine, FastAPI audit logging, Android Material 3, WebSocket/REST chat"
        ],
        [
            "Wednesday, 04 Nov 2026",
            "4 Hours",
            "Resolved critical AI Vision Classifier timeout bug causing SocketTimeoutException on Android listing score calculation. Diagnosed that 6MB raw camera photos expanded to 8.5MB base64 payloads causing WAN timeouts to external VLM. Implemented PIL thumbnailing (max 768x768 / 50KB JPEG), decoupled visual classification with non-blocking 3.5s timeout and graceful skip fallback, and increased Android OkHttpClient network timeouts to 45s with try-catch fallback in ScoreScreen.kt.",
            "VLM models downscale images internally, so high-resolution camera transfers waste WAN bandwidth without improving detection. Graceful degradation guarantees defect detection, condition classification, and risk scoring never freeze if external vision services experience latency.",
            "External VLM latency unpredictability; mitigated by strict non-blocking timeout wrappers and cached confidence thresholds (confidence >= 0.50) before triggering moderation stops.",
            "Computer Vision, Pillow (PIL) image compression, OkHttpClient tuning, Asynchronous Python (asyncio.wait_for), Fault-tolerant systems, Kotlin Retrofit"
        ],
        [
            "Thursday, 05 Nov 2026",
            "4 Hours",
            "Deployed and verified the complete stack on production Azure VM (13.70.40.126) behind Nginx reverse proxy (moonbase.qzz.io). Configured systemd service management, JWT secrets, and MongoDB indexing. Conducted end-to-end multi-model testing across M1 Defect Detection, M2 Condition Classification, M3 Authenticity, and Parivahan RC AI under cellular network conditions. Optimized UML Use Case diagrams for 16:9 widescreen presentation slides.",
            "Live cloud verification proved all core ML models and multi-factor risk calculations respond in under 4 seconds over mobile networks. The standardized UML diagram cleanly articulates the 9 primary actor-goal interactions for presentation and viva.",
            "Duplicate photo angles previously triggered false hard stops in the decision engine; tuned duplicate detection logic and verified valid test listings pass with appropriate trust ratings.",
            "Linux systemd, Azure Cloud VM, Nginx configuration, PlantUML diagramming, Mobile E2E network testing, MongoDB performance tuning"
        ]
    ]

    # Create table
    table = doc.add_table(rows=1, cols=6)
    table.style = "Table Grid"

    # Set table properties: center alignment, fixed layout
    tblPr = table._tbl.tblPr
    jc_xml = f'<w:jc {nsdecls("w")} w:val="center"/>'
    tblPr.append(parse_xml(jc_xml))

    layout_xml = f'<w:tblLayout {nsdecls("w")} w:type="fixed"/>'
    tblPr.append(parse_xml(layout_xml))

    col_widths_dxa = [1440, 1008, 3888, 3888, 2736, 2448]

    # Style header row
    header_row = table.rows[0]
    trPr = header_row._tr.get_or_add_trPr()
    trPr.append(parse_xml(f'<w:tblHeader {nsdecls("w")}/>'))
    trPr.append(parse_xml(f'<w:cantSplit {nsdecls("w")}/>'))

    for c_idx, cell in enumerate(header_row.cells):
        cell.text = headers[c_idx]
        tcPr = cell._tc.get_or_add_tcPr()
        
        # Width
        tcW = parse_xml(f'<w:tcW {nsdecls("w")} w:w="{col_widths_dxa[c_idx]}" w:type="dxa"/>')
        tcPr.append(tcW)
        
        # Shading (1F4E79)
        shd = parse_xml(f'<w:shd {nsdecls("w")} w:val="clear" w:color="auto" w:fill="1F4E79"/>')
        tcPr.append(shd)
        
        # Vertical align top
        vAlign = parse_xml(f'<w:vAlign {nsdecls("w")} w:val="top"/>')
        tcPr.append(vAlign)
        
        # Paragraph formatting
        p = cell.paragraphs[0]
        p.paragraph_format.space_before = Pt(1)
        p.paragraph_format.space_after = Pt(1)
        if p.runs:
            r = p.runs[0]
            r.bold = True
            r.font.name = "Calibri"
            r.font.size = Pt(9.5)
            r.font.color.rgb = RGBColor(0xFF, 0xFF, 0xFF)

    # Add data rows
    for row_vals in rows_data:
        row = table.add_row()
        trPr = row._tr.get_or_add_trPr()
        trPr.append(parse_xml(f'<w:cantSplit {nsdecls("w")}/>'))
        
        for c_idx, cell in enumerate(row.cells):
            cell.text = row_vals[c_idx]
            tcPr = cell._tc.get_or_add_tcPr()
            
            # Width
            tcW = parse_xml(f'<w:tcW {nsdecls("w")} w:w="{col_widths_dxa[c_idx]}" w:type="dxa"/>')
            tcPr.append(tcW)
            
            # Vertical align top
            vAlign = parse_xml(f'<w:vAlign {nsdecls("w")} w:val="top"/>')
            tcPr.append(vAlign)
            
            # Paragraph formatting
            p = cell.paragraphs[0]
            p.paragraph_format.space_before = Pt(1)
            p.paragraph_format.space_after = Pt(1)
            if p.runs:
                r = p.runs[0]
                r.bold = False
                r.font.name = "Calibri"
                r.font.size = Pt(9)

    # Add trailing spacing paragraph
    p_after = doc.add_paragraph()
    p_after.paragraph_format.space_after = Pt(2)

    doc.save(save_path)
    print(f"Successfully updated document and saved to: {save_path}")

if __name__ == "__main__":
    # Update target document directly (with backup preserved at BACKUP_PATH)
    update_diary(BACKUP_PATH, TARGET_PATH)
    print("Done! Target file updated successfully.")
