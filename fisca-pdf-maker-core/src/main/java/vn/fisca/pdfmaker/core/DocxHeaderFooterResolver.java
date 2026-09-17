package vn.fisca.pdfmaker.core;

import org.apache.poi.xwpf.model.XWPFHeaderFooterPolicy;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFHeaderFooter;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTBody;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTHdrFtrRef;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTP;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STHdrFtr;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Selects the header and footer parts of each section.
 *
 * <p>Each of the six header/footer types is inherited independently from the
 * nearest previous section that references it when the section has no
 * reference of that type. titlePg is not inherited.</p>
 */
final class DocxHeaderFooterResolver {

    private final XWPFDocument document;
    private final Map<Integer, PageDecoration> resolvedSections = new HashMap<>();
    private List<CTSectPr> orderedSections;

    DocxHeaderFooterResolver(XWPFDocument document) {
        this.document = document;
    }

    PageDecoration resolve(CTSectPr section) {
        int sectionIndex = indexOf(section);

        if (sectionIndex < 0) {
            return resolve(List.of(section));
        }

        return resolvedSections.computeIfAbsent(
                sectionIndex,
                index -> resolve(chainEndingAt(index))
        );
    }

    private PageDecoration resolve(List<CTSectPr> chain) {
        List<XWPFHeaderFooterPolicy> policies = new ArrayList<>(chain.size());

        for (CTSectPr section : chain) {
            policies.add(new XWPFHeaderFooterPolicy(document, section));
        }

        return new PageDecoration(
                new DecorationSet(
                        header(chain, policies, STHdrFtr.INT_DEFAULT),
                        footer(chain, policies, STHdrFtr.INT_DEFAULT)
                ),
                new DecorationSet(
                        header(chain, policies, STHdrFtr.INT_FIRST),
                        footer(chain, policies, STHdrFtr.INT_FIRST)
                ),
                new DecorationSet(
                        header(chain, policies, STHdrFtr.INT_EVEN),
                        footer(chain, policies, STHdrFtr.INT_EVEN)
                ),
                DocxStyles.onOff(DocxStyles.child(chain.getFirst().getDomNode(), "titlePg"), false)
        );
    }

    /**
     * Returns the section at the given index followed by the sections before
     * it, nearest first.
     */
    private List<CTSectPr> chainEndingAt(int sectionIndex) {
        List<CTSectPr> chain = new ArrayList<>();

        for (int index = sectionIndex; index >= 0; index--) {
            chain.add(orderedSections.get(index));
        }

        return chain;
    }

    /**
     * Sections in document order: w:sectPr of top-level body paragraphs, then
     * the body w:sectPr. This matches how the renderer assigns sections.
     */
    private int indexOf(CTSectPr section) {
        if (orderedSections == null) {
            orderedSections = new ArrayList<>();

            for (XWPFParagraph paragraph : document.getParagraphs()) {
                CTP ctParagraph = paragraph.getCTP();

                if (ctParagraph.isSetPPr() && ctParagraph.getPPr().isSetSectPr()) {
                    orderedSections.add(ctParagraph.getPPr().getSectPr());
                }
            }

            CTBody body = document.getDocument().getBody();

            if (body.isSetSectPr()) {
                orderedSections.add(body.getSectPr());
            }
        }

        for (int index = 0; index < orderedSections.size(); index++) {
            if (orderedSections.get(index).getDomNode() == section.getDomNode()) {
                return index;
            }
        }

        return -1;
    }

    private XWPFHeaderFooter header(
            List<CTSectPr> chain,
            List<XWPFHeaderFooterPolicy> policies,
            int type
    ) {
        for (int index = 0; index < chain.size(); index++) {
            if (!hasReference(chain.get(index).getHeaderReferenceList(), type)) {
                continue;
            }

            XWPFHeaderFooterPolicy policy = policies.get(index);

            return switch (type) {
                case STHdrFtr.INT_FIRST -> policy.getFirstPageHeader();
                case STHdrFtr.INT_EVEN -> policy.getEvenPageHeader();
                default -> policy.getDefaultHeader();
            };
        }

        return null;
    }

    private XWPFHeaderFooter footer(
            List<CTSectPr> chain,
            List<XWPFHeaderFooterPolicy> policies,
            int type
    ) {
        for (int index = 0; index < chain.size(); index++) {
            if (!hasReference(chain.get(index).getFooterReferenceList(), type)) {
                continue;
            }

            XWPFHeaderFooterPolicy policy = policies.get(index);

            return switch (type) {
                case STHdrFtr.INT_FIRST -> policy.getFirstPageFooter();
                case STHdrFtr.INT_EVEN -> policy.getEvenPageFooter();
                default -> policy.getDefaultFooter();
            };
        }

        return null;
    }

    /**
     * A reference without w:type is a default reference.
     */
    private static boolean hasReference(List<CTHdrFtrRef> references, int type) {
        for (CTHdrFtrRef reference : references) {
            STHdrFtr.Enum declaredType = reference.getType();
            int referenceType = declaredType == null ? STHdrFtr.INT_DEFAULT : declaredType.intValue();

            if (referenceType == type) {
                return true;
            }
        }

        return false;
    }

    /** Header and footer parts; either may be null. */
    record DecorationSet(XWPFHeaderFooter header, XWPFHeaderFooter footer) {

        static DecorationSet empty() {
            return new DecorationSet(null, null);
        }
    }

    record PageDecoration(
            DecorationSet defaultPage,
            DecorationSet firstPage,
            DecorationSet evenPage,
            boolean titlePage
    ) {
        PageDecoration {
            if (defaultPage == null) {
                defaultPage = DecorationSet.empty();
            }

            if (firstPage == null) {
                firstPage = DecorationSet.empty();
            }

            if (evenPage == null) {
                evenPage = DecorationSet.empty();
            }
        }

        static PageDecoration empty() {
            return new PageDecoration(
                    DecorationSet.empty(),
                    DecorationSet.empty(),
                    DecorationSet.empty(),
                    false
            );
        }

        /**
         * Selects the header/footer set for a page.
         *
         * @param pageInSection one-based page index inside the section
         * @param pageNumber displayed page number after pgNumType restarts
         * @param evenAndOddHeaders document-level even/odd setting
         * @return decoration set for the page
         */
        DecorationSet forPage(int pageInSection, int pageNumber, boolean evenAndOddHeaders) {
            if (titlePage && pageInSection == 1) {
                return firstPage;
            }

            if (evenAndOddHeaders && pageNumber % 2 == 0) {
                return evenPage;
            }

            return defaultPage;
        }
    }
}
