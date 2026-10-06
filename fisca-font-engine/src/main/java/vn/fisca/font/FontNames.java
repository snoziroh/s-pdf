package vn.fisca.font;

/** Name strings from the 'name' table (IDs 1, 2, 4 and 6); an absent name is the empty string. */
public record FontNames(String family, String subfamily, String fullName, String postScriptName) {

    public static final FontNames EMPTY = new FontNames("", "", "", "");
}
