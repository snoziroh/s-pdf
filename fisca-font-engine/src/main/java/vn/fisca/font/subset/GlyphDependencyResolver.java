package vn.fisca.font.subset;

import vn.fisca.font.FontFormatException;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * Computes the transitive closure of a glyph set under composite-glyph components: if A is composite over B and C and
 * B over D, asking for A yields {A, B, C, D}. GID 0 (.notdef) is always included. A component cycle, an invalid
 * component glyph id, a nesting deeper than {@code maxDepth} or too many components are {@link FontFormatException}s;
 * recursion is bounded by {@code maxDepth}, so hostile fonts cannot overflow the stack.
 */
final class GlyphDependencyResolver {

    private final GlyphSource source;
    private final int maxDepth;
    private final int maxComponents;

    private final SortedSet<Integer> closure = new TreeSet<>();
    private final Set<Integer> onPath = new HashSet<>();

    private GlyphDependencyResolver(GlyphSource source, int maxDepth, int maxComponents) {
        this.source = source;
        this.maxDepth = maxDepth;
        this.maxComponents = maxComponents;
    }

    static SortedSet<Integer> close(GlyphSource source, Collection<Integer> glyphIds, int maxDepth,
                                    int maxComponents) {
        GlyphDependencyResolver resolver = new GlyphDependencyResolver(source, maxDepth, maxComponents);
        resolver.visit(0, 0);
        for (int glyphId : glyphIds) {
            if (glyphId < 0 || glyphId >= source.numGlyphs()) {
                throw new IllegalArgumentException("Glyph id " + glyphId + " outside 0.." + (source.numGlyphs() - 1));
            }
            resolver.visit(glyphId, 0);
        }
        return resolver.closure;
    }

    private void visit(int glyphId, int depth) {
        if (depth > maxDepth) {
            throw new FontFormatException("Composite glyph nesting deeper than " + maxDepth + " at glyph " + glyphId);
        }
        if (onPath.contains(glyphId)) {
            throw new FontFormatException("Composite glyph " + glyphId + " contains itself");
        }
        if (!closure.add(glyphId)) {
            return; // already expanded
        }
        onPath.add(glyphId);
        byte[] bytes = source.glyphBytes(glyphId);
        for (GlyphSource.Component component : GlyphSource.components(bytes, glyphId, maxComponents)) {
            if (component.glyphId() >= source.numGlyphs()) {
                throw new FontFormatException("Composite glyph " + glyphId + " references glyph "
                        + component.glyphId() + " but the font has " + source.numGlyphs());
            }
            visit(component.glyphId(), depth + 1);
        }
        onPath.remove(glyphId);
    }
}
