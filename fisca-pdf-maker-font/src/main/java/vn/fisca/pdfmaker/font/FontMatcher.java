package vn.fisca.pdfmaker.font;

import vn.fisca.pdfmaker.model.style.FontSlant;
import vn.fisca.pdfmaker.model.style.FontWeight;

import java.util.List;
import java.util.Optional;

/**
 * Selects a font face from a set of faces belonging to one family.
 *
 * <p>The matcher is separated from the resolver so more advanced matching
 * rules can be introduced later without changing the resolver contract.</p>
 */
public interface FontMatcher {

    /**
     * Matches a font face.
     *
     * @param candidates faces belonging to the same family
     * @param weight requested weight
     * @param slant requested slant
     * @return matching face, or empty when none matches
     */
    Optional<FontFace> match(
            List<FontFace> candidates,
            FontWeight weight,
            FontSlant slant
    );
}