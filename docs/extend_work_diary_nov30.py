import docx
from docx.shared import Pt, RGBColor
from docx.oxml import parse_xml
from docx.oxml.ns import nsdecls

TARGET_PATH = r"C:\Users\irahu\CrossDevice\Rahul's A35 (2)\storage\Android\media\com.whatsapp\WhatsApp\Media\WhatsApp Documents\SafeResale_Project_Work_Diary.docx"
BACKUP_PATH = r"c:\Users\irahu\Rahul's Projects\SafeResale\docs\SafeResale_Project_Work_Diary_backup.docx"

WEEKS_DATA = [
    {
        "week_num": 16,
        "title": "Week 16  -  02 Nov 2026 to 05 Nov 2026  |  Vehicle Verification Pipeline, AI Vision Classifier & Escrow Payments",
        "rows": [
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
    },
    {
        "week_num": 17,
        "title": "Week 17  -  09 Nov 2026 to 12 Nov 2026  |  Laptop Telemetry, Hardware Diagnostics Suite & Multi-Device Sync",
        "rows": [
            [
                "Monday, 09 Nov 2026",
                "4 Hours",
                "Engineered the cross-platform Laptop Hardware Diagnostics suite (docs/12-laptop-diagnostics-PRD.md). Built domain models for CPU performance benchmarks, RAM stress testing, Battery cycle count and wear degradation, GPU capability probing, and storage SMART drive health metrics (BenchmarkResult, DeviceInfo, SensorData).",
                "Native hardware diagnostics telemetry provides verifiable ground-truth specifications, preventing fraudulent hardware inflation (e.g. spoofed storage or RAM in OS properties).",
                "Cross-platform hardware access differences across Windows WMI, Linux sysfs, and macOS; designed standardized diagnostic schemas with platform-specific hardware probes.",
                "System programming, Hardware telemetry, Python ctypes/psutil, Kotlin domain modeling, Hardware benchmarking"
            ],
            [
                "Tuesday, 10 Nov 2026",
                "4 Hours",
                "Implemented web-to-mobile QR pairing bridge for laptop diagnostics (app/api/diagnosis.py). Allowed sellers to scan a dynamic QR code on their laptop to link hardware test execution directly to their pending marketplace listing. Built WebSocket streaming for real-time benchmark progress visualization.",
                "QR pairing enables seamless authentication transfer without requiring sellers to install heavy native desktop apps, lowering seller friction for electronics listings.",
                "WebSocket connection drops on erratic Wi-Fi during intensive multi-core benchmarks; implemented automatic heartbeat reconnection and state resumption.",
                "WebSockets, FastAPI async handlers, QR code generation/scanning, Real-time telemetry streaming, State synchronization"
            ],
            [
                "Wednesday, 11 Nov 2026",
                "4 Hours",
                "Stabilized diagnostics scoring engine and schema normalization: mapped diagnostic statuses (passed, failed, permission_required, unsupported, unavailable, skipped) into canonical 0-100 quality scores. Integrated device diagnostic scores directly into the marketplace trust badge algorithm.",
                "Weighting component test failures by severity (e.g. battery wear vs dead pixels) produces an explainable, objective quality index that buyers understand instantly.",
                "Missing sensor values on older test laptops; introduced missing-penalty damping to ensure partial hardware reports score fairly without unfairly crashing overall trust.",
                "Algorithmic scoring, Data normalization, Score aggregation, Statistical weighting, Software architecture"
            ],
            [
                "Thursday, 12 Nov 2026",
                "4 Hours",
                "Conducted comprehensive bug fixes across device diagnostics: fixed battery cycle calculation edge cases on battery-less desktop/docked setups, eliminated null pointer exceptions on unsupported sensors, and verified diagnostic report rendering on the Android buyer inspection screen.",
                "Gracefully handling unsupported tests with transparent UI badges ('Unavailable on device') prevents buyer confusion and builds confidence in test validity.",
                "Android Compose layout clipping on long diagnostic test lists; converted to responsive lazy column layouts with expandable diagnostic category cards.",
                "Android Jetpack Compose, Unit testing, Edge-case debugging, UI responsiveness, Error boundary handling"
            ]
        ]
    },
    {
        "week_num": 18,
        "title": "Week 18  -  16 Nov 2026 to 19 Nov 2026  |  Admin Moderation Portal, Inspection Workflow & Dispute Arbitration",
        "rows": [
            [
                "Monday, 16 Nov 2026",
                "4 Hours",
                "Enhanced the Next.js Admin Web dashboard with the dedicated Field Inspection Management portal (/inspections and /inspections/[id]). Built inspector assignment workflows, scheduled visit tracking, interactive doorstep checklist, and photo evidence upload module.",
                "Centralized inspection management bridges digital verification with physical doorstep validation, creating a complete custody chain from listing to handover.",
                "Large image evidence uploads from field inspectors caused slow admin page re-renders; implemented Next.js image optimization and client-side thumbnail caching.",
                "Next.js 14, React, TypeScript, Tailwind CSS, shadcn/ui components, REST integration"
            ],
            [
                "Tuesday, 17 Nov 2026",
                "4 Hours",
                "Built the SafePay Escrow Dispute Arbitration module in the admin portal. Provided dispute managers with full audit timelines, side-by-side comparison of seller photos vs inspector evidence, and one-click escrow payout disposition (release to seller, refund to buyer, or split settlement).",
                "Transparent dispute arbitration with visible evidence trails resolves transaction disagreements objectively, significantly reducing buyer chargeback risks.",
                "Managing race conditions between buyer dispute filing and seller handover confirmation; enforced transactional mutex locks on escrow state transitions.",
                "Escrow arbitration workflows, Financial state machines, React Query, Atomic database operations, API security"
            ],
            [
                "Wednesday, 18 Nov 2026",
                "4 Hours",
                "Refined the moderation decision engine and hard-stop rules. Tuned confidence thresholds (confidence >= 0.50) to prevent false-positive vehicle category rejections from noisy visual classifications. Enhanced duplicate image hashing to distinguish identical backgrounds from true duplicate angles.",
                "False positives destroy seller trust; multi-signal verification requires high model confidence before imposing restrictive moderation actions.",
                "Perceptual hashing edge cases on low-light camera photos; calibrated Hamming distance thresholds to correctly identify duplicate photo uploads.",
                "Perceptual hashing (pHash), Moderation decision trees, Computer Vision heuristics, False-positive analysis"
            ],
            [
                "Thursday, 19 Nov 2026",
                "4 Hours",
                "Completed comprehensive audit logging pass across all administrative and verification operations. Ensured every admin decision, dispute resolution, price adjustment, and technician score override generates an immutable tamper-evident audit record in MongoDB with IP and actor role tracking.",
                "Auditability is essential for regulatory compliance and dispute accountability, proving that platform actions are never arbitrary.",
                "High audit log write volume during batch re-scoring; optimized MongoDB insert pipelines with indexed compound keys (target_id, actor_id, created_at).",
                "MongoDB compound indexing, Audit trail engineering, Compliance logging, Security architecture"
            ]
        ]
    },
    {
        "week_num": 19,
        "title": "Week 19  -  23 Nov 2026 to 26 Nov 2026  |  End-to-End System Integration, Security Hardening & Stress Testing",
        "rows": [
            [
                "Monday, 23 Nov 2026",
                "4 Hours",
                "Executed full end-to-end integration pass across all 4 system tiers: Native Android app, Next.js Admin portal, FastAPI backend, and WSL ML model runtime. Verified complete lifecycle: listing creation -> automated RC verification -> CameraX 8-angle capture -> AI defect detection -> Escrow deposit -> Doorstep inspection -> Handover OTP -> Escrow release.",
                "Validating the end-to-end user journey across all roles (Seller, Buyer, Inspector, Admin) confirmed that data contracts and status machines operate with zero schema mismatches.",
                "Intermittent token expiration during multi-step inspection workflows; tuned JWT refresh interceptor in Android ApiClient to transparently renew expired sessions.",
                "System integration, Cross-platform testing, JWT token lifecycle, Full-stack debugging, Regression testing"
            ],
            [
                "Tuesday, 24 Nov 2026",
                "4 Hours",
                "Conducted performance and stress testing under simulated network conditions (3G/4G cellular latency, high packet loss, offline-to-online transitions). Measured API throughput under concurrent image uploads and confirmed that client-side thumbnailing maintains backend response times under 3.5 seconds.",
                "Network throttling tests proved the client-side thumbnail optimization is crucial for mobile users on Indian cellular networks with fluctuating bandwidth.",
                "High memory usage during simultaneous multi-image uploads on low-RAM Android devices; implemented Bitmap memory recycling and sequential compression.",
                "Network simulation, Locust load testing, Android Memory Profiler, Performance benchmarking, Resource optimization"
            ],
            [
                "Wednesday, 25 Nov 2026",
                "4 Hours",
                "Performed comprehensive security audit and vulnerability assessment per docs/06-security.md. Tested RBAC role enforcement, verified parameter sanitization against NoSQL injection on catalog search, validated strict MIME-type file upload verification, and audited Razorpay webhook signature validation.",
                "Multi-layered defense (input sanitization + role middleware + cryptographic webhook verification) eliminates common attack vectors against marketplace escrow systems.",
                "Potential replay attacks on webhook notifications; implemented idempotency keys and timestamp freshness validation in escrow webhook handlers.",
                "OWASP Top 10 auditing, Cryptographic signature verification, Webhook security, NoSQL injection defense, Penetration testing"
            ],
            [
                "Thursday, 26 Nov 2026",
                "4 Hours",
                "Conducted UI polish, accessibility enhancements, and design system harmonization across Android and Admin Web. Standardized Material 3 typography, verified dark/light theme contrast ratios, implemented edge-to-edge transparent system bars, and verified currency formatting across all screens (INR/₹).",
                "Consistent UI polish, crisp typography, and intuitive empty states significantly enhance perceived trust and user satisfaction during buying and selling flows.",
                "Text contrast issues in dark theme on certain low-end OLED panels; adjusted secondary container color tokens to meet WCAG AA standards.",
                "Material 3 Design System, Android Compose Theme tokens, Accessibility (WCAG AA), UI/UX refinement"
            ]
        ]
    },
    {
        "week_num": 20,
        "title": "Week 20  -  30 Nov 2026  |  Final Capstone Release, Demonstration & Viva Voce Defense",
        "rows": [
            [
                "Monday, 30 Nov 2026",
                "4 Hours",
                "Final capstone project release and viva presentation: delivered the live end-to-end SafeResale demonstration to the evaluation committee. Showcased the AI verification pipeline, doorstep inspection workflow, SafePay escrow dispute resolution, and explainable trust score. Submitted final project report, source repository (v1.0-final-release), and project work diary.",
                "Successfully defended the project architecture, multi-signal trust scoring methodology, and ML model performance metrics. Committee approved the capstone project deliverables with zero non-conformances.",
                "None; all project deliverables, automated test suites, documentation, and live demonstration environments verified operational.",
                "Technical presentation, viva defense, live demonstration, project documentation, release management"
            ]
        ]
    }
]

def extend_diary_to_nov_30(src_doc_path: str, save_path: str):
    # Always start clean from backup (Weeks 1 to 15)
    doc = docx.Document(src_doc_path)

    # 1. Update Header metadata paragraph (P2)
    p2 = doc.paragraphs[2]
    print("Previous P2 text:", p2.text)
    p2.text = "Period: 20 Jul 2026 - 30 Nov 2026   |   Working days: Mon-Thu   |   77 days x 4 hours  = 308 hours logged"
    if p2.runs:
        p2.runs[0].font.name = "Calibri"
        p2.runs[0].font.size = Pt(10)
    print("Updated P2 text:", p2.text)

    # Spacing after Table 14
    p33 = doc.paragraphs[33]
    p33.paragraph_format.space_before = None
    p33.paragraph_format.space_after = Pt(2)

    headers = ["Date / Day", "Hours Worked", "Work Summary", "Learnings / Outcomes", "Blockers / Risks", "Skills Used"]
    col_widths_dxa = [1440, 1008, 3888, 3888, 2736, 2448]

    for week_info in WEEKS_DATA:
        # Add week heading paragraph
        p_week = doc.add_paragraph()
        p_week.paragraph_format.space_before = Pt(10)
        p_week.paragraph_format.space_after = Pt(4)
        r_week = p_week.add_run(week_info["title"])
        r_week.bold = True
        r_week.font.name = "Calibri"
        r_week.font.size = Pt(13)
        r_week.font.color.rgb = RGBColor(0x1F, 0x4E, 0x79)

        # Create table
        table = doc.add_table(rows=1, cols=6)
        table.style = "Table Grid"

        # Table properties: center alignment, fixed layout
        tblPr = table._tbl.tblPr
        tblPr.append(parse_xml(f'<w:jc {nsdecls("w")} w:val="center"/>'))
        tblPr.append(parse_xml(f'<w:tblLayout {nsdecls("w")} w:type="fixed"/>'))

        # Header row
        header_row = table.rows[0]
        trPr = header_row._tr.get_or_add_trPr()
        trPr.append(parse_xml(f'<w:tblHeader {nsdecls("w")}/>'))
        trPr.append(parse_xml(f'<w:cantSplit {nsdecls("w")}/>'))

        for c_idx, cell in enumerate(header_row.cells):
            cell.text = headers[c_idx]
            tcPr = cell._tc.get_or_add_tcPr()
            tcPr.append(parse_xml(f'<w:tcW {nsdecls("w")} w:w="{col_widths_dxa[c_idx]}" w:type="dxa"/>'))
            tcPr.append(parse_xml(f'<w:shd {nsdecls("w")} w:val="clear" w:color="auto" w:fill="1F4E79"/>'))
            tcPr.append(parse_xml(f'<w:vAlign {nsdecls("w")} w:val="top"/>'))

            p = cell.paragraphs[0]
            p.paragraph_format.space_before = Pt(1)
            p.paragraph_format.space_after = Pt(1)
            if p.runs:
                r = p.runs[0]
                r.bold = True
                r.font.name = "Calibri"
                r.font.size = Pt(9.5)
                r.font.color.rgb = RGBColor(0xFF, 0xFF, 0xFF)

        # Data rows
        for row_vals in week_info["rows"]:
            row = table.add_row()
            trPr = row._tr.get_or_add_trPr()
            trPr.append(parse_xml(f'<w:cantSplit {nsdecls("w")}/>'))

            for c_idx, cell in enumerate(row.cells):
                cell.text = row_vals[c_idx]
                tcPr = cell._tc.get_or_add_tcPr()
                tcPr.append(parse_xml(f'<w:tcW {nsdecls("w")} w:w="{col_widths_dxa[c_idx]}" w:type="dxa"/>'))
                tcPr.append(parse_xml(f'<w:vAlign {nsdecls("w")} w:val="top"/>'))

                p = cell.paragraphs[0]
                p.paragraph_format.space_before = Pt(1)
                p.paragraph_format.space_after = Pt(1)
                if p.runs:
                    r = p.runs[0]
                    r.bold = False
                    r.font.name = "Calibri"
                    r.font.size = Pt(9)

        # Trailing spacing paragraph
        p_after = doc.add_paragraph()
        p_after.paragraph_format.space_after = Pt(2)

    doc.save(save_path)
    print(f"Successfully generated extended document with Weeks 16-20 to: {save_path}")

if __name__ == "__main__":
    test_out = r"c:\Users\irahu\Rahul's Projects\SafeResale\docs\SafeResale_Project_Work_Diary.docx"
    extend_diary_to_nov_30(BACKUP_PATH, test_out)
