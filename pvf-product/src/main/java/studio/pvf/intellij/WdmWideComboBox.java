package studio.pvf.intellij;

import com.intellij.openapi.ui.ComboBoxWithWidePopup;
import javax.swing.JComboBox;

/** Darcula queries this interface while positioning the popup on the current monitor. */
final class WdmWideComboBox extends ComboBoxWithWidePopup<WdmReferenceCatalog.Option> {
    static JComboBox<WdmReferenceCatalog.Option> create(){return new WdmWideComboBox();}
    @Override public int getMinimumPopupWidth(){return WdmChoiceDisplay.popupWidth(this);}
}
