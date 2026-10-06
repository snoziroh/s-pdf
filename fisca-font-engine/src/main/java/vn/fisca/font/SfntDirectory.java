package vn.fisca.font;

import java.util.List;
import java.util.Optional;

public record SfntDirectory(long scalerType, List<SfntTableRecord> tables) {

    public SfntDirectory {
        tables = List.copyOf(tables);
    }

    public Optional<SfntTableRecord> find(String tag) {
        return tables.stream().filter(table -> table.tag().equals(tag)).findFirst();
    }
}
