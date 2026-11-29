package studio.pvf.workspace;

import java.util.Locale;

/** Confirm the country/version's independent-drop index dialect before initializing a zero-byte member. */
public final class IndependentDropEncoding {
    static final String INDEX="etc/independentdrop.lst";
    private IndependentDropEncoding(){}
    public static boolean isPool(String path){
        String p=path.replace('\\','/').toLowerCase(Locale.ROOT);
        String prefix="etc/independentdrop/";
        return p.startsWith(prefix) && p.endsWith(".etc") && p.length()>prefix.length()+4 && p.indexOf('/',prefix.length())<0;
    }
}
