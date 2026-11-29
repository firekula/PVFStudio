package studio.pvf.intellij;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import static org.junit.jupiter.api.Assertions.*;

final class AuthoringReferenceAssetTest {
    @Test void directKoreanTextIsVisibleAndEditableWhenRichTextReopens() throws Exception {
        String path = "aicharacter/doc/apc bug report.rtf";
        var korean = java.nio.charset.Charset.forName("MS949");
        var archive = java.nio.charset.Charset.forName("Big5");
        String source = "{\\rtf1\\ansi\\ansicpg949 가한글}";
        byte[] original = (source + "\0").getBytes(korean);
        var document = AttachmentDocument.parse("rich-text",
                studio.pvf.workspace.NativeAttachmentCodec.decode(path, original, archive));
        assertEquals(korean, document.rtfCharset());
        var row = document.rows().stream().filter(r -> r.display().equals("가한글")).findFirst().orElseThrow();
        String edit = document.edit(document.rows().indexOf(row), "안녕").applyTo(source);
        byte[] saved = studio.pvf.workspace.NativeAttachmentCodec.encode(path, edit, original, archive);
        assertEquals(0, saved[saved.length - 1]);
        var reopened = AttachmentDocument.parse("rich-text",
                studio.pvf.workspace.NativeAttachmentCodec.decode(path, saved, archive));
        assertTrue(reopened.rows().stream().anyMatch(r -> r.display().equals("안녕")));
    }

    @Test void recognizesOnlyObservedBodiesAndValidatesNamedFields() throws Exception {
        String path="aicharacter/doc/apc bug report.rtf";
        assertTrue(AuthoringReferenceAsset.matches(path,true));
        assertFalse(AuthoringReferenceAsset.matches(path,false));
        assertFalse(AuthoringReferenceAsset.matches("other/doc/help.rtf",true));
        var doc=AuthoringReferenceAsset.Fragment.read("#PVF_File\n[example] 2 `sample` 1.5f");
        assertEquals("example",doc.value(0));
        assertEquals("#PVF_File\n[example] 3 `sample` 1.5f",doc.edit(1,"3").applyTo(doc.source().text()));
        assertThrows(IOException.class,()->doc.edit(0,"broken]\n[tag"));
        assertThrows(IOException.class,()->doc.edit(1,"2.5"));
        var blank=AuthoringReferenceAsset.Fragment.read("#PVF_File\n");
        assertEquals(0,blank.source().tokens().size());
        String added=blank.add("整数","42").applyTo(blank.source().text());
        assertEquals("42",AuthoringReferenceAsset.Fragment.read(added).value(0));
    }
}
