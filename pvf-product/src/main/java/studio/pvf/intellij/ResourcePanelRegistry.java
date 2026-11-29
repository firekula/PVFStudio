package studio.pvf.intellij;

/** Purpose routing shared by the desktop and the sample inventory. Payload signatures are checked before this lookup. */
final class ResourcePanelRegistry {
    private ResourcePanelRegistry() {}
    static String forPath(String path, boolean binaryScript) {
        path = RemainingVariantRoutes.logicalPath(path,binaryScript);
        String etc=RemainingEtcPanel.kind(path);
        if(!etc.isEmpty())return etc;
        String catalog=RemainingCatalog.kind(path);
        if(!catalog.isEmpty())return catalog;
        if(!binaryScript&&path.equals("sample/tutorialtipsample.etc"))return "sample-tutorial";
        if(!IndependentDropDesignPanel.kind(path).isEmpty())return "independent-drop";
        String language=LanguageDesignPanel.kind(path);
        if (!binaryScript && !language.isEmpty())return language;
        if(AuthoringReferenceAsset.matches(path,binaryScript))return AuthoringReferenceAsset.KIND;
        String attachment = AttachmentDesignPanel.kind(path);
        if (!attachment.isEmpty()) return attachment;
        if (studio.pvf.preview.ParticleScript.isResourcePath(path)) return "particle";
        if (path.endsWith(".cam")) return "camera";
        if (path.endsWith(".hsp")) return "effect-points";
        if (path.endsWith(".bak")) return "backup-compare";
        if (!ParameterTableDesignPanel.kind(path).isEmpty())return "parameter-table";
        if (path.endsWith(".til")) return "tile";
        String narrative = NarrativeDesignPanel.kind(path);
        if (!narrative.isEmpty()) return narrative;
        String motion = MotionLogicPanel.kind(path);
        if (!motion.isEmpty()) return motion;
        String recordBook = RecordBookProfiles.kind(path);
        if (!recordBook.isEmpty()) return recordBook;
        String region = RegionDesignPanel.kind(path);
        if (!region.isEmpty()) return region;
        String actor = ActorDesignPanel.kind(path);
        if (!actor.isEmpty()) return actor;
        String rules = EtcRulesDesignPanel.kind(path);
        if (!rules.isEmpty()) return rules;
        String scalar = ScalarDataDesignPanel.kind(path);
        if (!scalar.isEmpty()) return scalar;
        String kind = EquipmentDesignPanel.kind(path);
        if (!kind.isEmpty()) return kind;
        kind = ItemDesignPanel.kind(path);
        if (!kind.isEmpty()) return kind;
        if (path.endsWith(".skl")) return "skill";
        kind = ShopDesignPanel.kind(path);
        if (!kind.isEmpty()) return kind;
        kind = QuestDesignPanel.kind(path);
        if (!kind.isEmpty()) return kind;
        if (path.endsWith(".map")) return "map";
        if (path.endsWith(".dgn")) return "dgn";
        if (path.endsWith(".cbt")) return "button-skin";
        if (path.endsWith(".ani") || path.endsWith(".ani_new") || studio.pvf.workspace.BinaryAniCodec.isVariant(path)) return "animation";
        kind = InputSequenceDesignPanel.kind(path);
        if (!kind.isEmpty()) return kind;
        kind = CashShopDesignPanel.kind(path);
        if (!kind.isEmpty()) return kind;
        kind = RuleDesignPanel.kind(path);
        if (!kind.isEmpty()) return kind;
        String regionalIndex=LocaleIndexDesignPanel.kind(path);
        return regionalIndex.isEmpty()?IndexDesignPanel.kind(path):regionalIndex;
    }
}
