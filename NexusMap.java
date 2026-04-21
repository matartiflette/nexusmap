package osint;

import javafx.application.Application;
import javafx.geometry.*;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.*;
import javafx.scene.layout.*;
import javafx.scene.paint.*;
import javafx.scene.shape.*;
import javafx.scene.text.*;
import javafx.stage.*;
import javafx.collections.*;
import javafx.scene.effect.*;
import javafx.scene.canvas.Canvas;
import javafx.geometry.Insets;
import java.util.*;
import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;

public class NexusMap extends Application {

    // ── Modèles ──────────────────────────────────────────────────────────────

    enum TypeEntite {
        PERSONNE("👤", "Personne",   "#00d4ff"),
        COMPTE  ("🐦", "Compte",     "#7fff00"),
        EMAIL   ("✉",  "Email",      "#00d4ff"),
        TELEPHONE("📱","Téléphone",  "#bb88ff"),
        IP      ("🖥",  "IP",         "#ff6b35"),
        DOMAINE ("🌐", "Domaine",    "#ff6b35"),
        LIEU    ("📍", "Lieu",       "#ffcc00"),
        ORG     ("🏢", "Org",        "#ff8888"),
        IMAGE   ("🖼",  "Image",      "#ffaa00"),
        DOCUMENT("📄", "Document",   "#88cc88");

        final String icone, label, couleur;
        TypeEntite(String i, String l, String c){ icone=i; label=l; couleur=c; }
    }

    enum TypeRelation {
        LIEN("Lié à","#00d4ff"),
        POSSESSION("Possède","#7fff00"),
        COMMUNICATION("Communique","#ff6b35"),
        RESOLUTION("Résout vers","#ffcc00"),
        MEMBRE("Membre de","#bb88ff"),
        ALIAS("Alias","#ff88aa");
        final String label, couleur;
        TypeRelation(String l, String c){ label=l; couleur=c; }
    }

    static class Noeud {
        static int compteur = 0;
        final String id;
        TypeEntite type;
        String label;
        double x, y;
        String urlImage = "";

        Noeud(TypeEntite t, double x, double y){
            this.id = "n" + (++compteur);
            this.type = t;
            this.label = getDefaut(t);
            this.x = x; this.y = y;
        }

        static String getDefaut(TypeEntite t){
            return switch(t){
                case PERSONNE   -> "Jean Dupont";
                case COMPTE     -> "@utilisateur";
                case EMAIL      -> "user@domaine.fr";
                case TELEPHONE  -> "+33 6 00 00 00";
                case IP         -> "192.168.1.1";
                case DOMAINE    -> "exemple.fr";
                case LIEU       -> "48.8566, 2.3522";
                case ORG        -> "Organisation";
                case IMAGE      -> "photo.png";
                case DOCUMENT   -> "fichier.pdf";
            };
        }
    }

    static class Arete {
        static int compteur = 0;
        final String id;
        Noeud source, cible;
        TypeRelation type;
        Arete(Noeud s, Noeud c, TypeRelation t){
            this.id = "e" + (++compteur);
            source=s; cible=c; type=t;
        }
    }

    // ── État global ───────────────────────────────────────────────────────────

    final List<Noeud>  noeuds = new ArrayList<>();
    final List<Arete>  aretes = new ArrayList<>();
    final Map<String, VueNoeud> vues = new HashMap<>();

    Noeud noeudSelectionne = null;
    Arete areteSelectionnee = null;
    String outilActif = "selectionner"; // selectionner | connecter | panoramique
    TypeRelation relationActuelle = TypeRelation.LIEN;
    Noeud sourceConnexion = null;

    // Canvas principal
    Pane canvasPane;
    Line ligneTemporaire;
    Label etiquetteStatut;
    VBox inspecteurContenu;
    Label compteurNoeuds, compteurAretes;

    // Panoramique
    double panStartX, panStartY, panOffsetX = 0, panOffsetY = 0;

    // Zoom
    double zoomScale = 1.0;
    static final double ZOOM_MIN = 0.2;
    static final double ZOOM_MAX = 3.0;
    static final double ZOOM_STEP = 0.1;

    // Undo (Ctrl+Z)
    interface Action { void annuler(); }
    final Deque<Action> historiqueUndo = new ArrayDeque<>();

    Stage fenetrePrincipale;

    // ── Lancement ─────────────────────────────────────────────────────────────

    @Override
    public void start(Stage stage) {
        stage.setTitle("NexusMap — Analyse OSINT");
        this.fenetrePrincipale = stage;

        BorderPane racine = new BorderPane();
        racine.setStyle("-fx-background-color: #060a0f;");

        racine.setTop(creerBarreOutils());
        racine.setLeft(creerPanneauGauche());
        racine.setCenter(creerCanvas());
        racine.setRight(creerInspecteur());
        racine.setBottom(creerBarreStatut());

        Scene scene = new Scene(racine, 1280, 780);
        scene.setFill(Color.web("#060a0f"));
        scene.setOnKeyPressed(this::gererTouche);

        stage.setScene(scene);
        stage.show();

        chargerDemo();
    }

    // ── Barre d'outils ────────────────────────────────────────────────────────

    HBox creerBarreOutils() {
        HBox barre = new HBox(8);
        barre.setPadding(new Insets(6, 12, 6, 12));
        barre.setAlignment(Pos.CENTER_LEFT);
        barre.setStyle("-fx-background-color: #0b1118; -fx-border-color: #1a2a3a; -fx-border-width: 0 0 1 0;");

        Label logo = new Label("NEXUS");
        logo.setStyle("-fx-text-fill: #00d4ff; -fx-font-family: 'Courier New'; -fx-font-size: 17px; -fx-font-weight: bold;");
        Label logoSuite = new Label("MAP");
        logoSuite.setStyle("-fx-text-fill: #ff6b35; -fx-font-family: 'Courier New'; -fx-font-size: 17px; -fx-font-weight: bold;");

        Separator sep1 = new Separator(Orientation.VERTICAL);
        sep1.setStyle("-fx-background-color: #1a2a3a;");

        Button btnSelect = creerBoutonTool("✦ SÉLECTIONNER", "selectionner");
        Button btnConnect = creerBoutonTool("⟶ CONNECTER", "connecter");
        Button btnPano   = creerBoutonTool("✥ PANORAMIQUE", "panoramique");

        Separator sep2 = new Separator(Orientation.VERTICAL);
        Button btnFit   = creerBoutonAction("⊞ AJUSTER");
        Button btnClear = creerBoutonAction("✕ VIDER");

        btnFit.setOnAction(e -> ajusterVue());
        btnClear.setOnAction(e -> viderGraphe());
        btnSelect.setOnAction(e -> setOutil("selectionner"));
        btnConnect.setOnAction(e -> setOutil("connecter"));
        btnPano.setOnAction(e -> setOutil("panoramique"));

        Separator sep2b = new Separator(Orientation.VERTICAL);
        Button btnZoomIn  = creerBoutonAction("＋ ZOOM");
        Button btnZoomOut = creerBoutonAction("－ ZOOM");
        Button btnZoomReset = creerBoutonAction("⊙ 100%");
        btnZoomIn.setOnAction(e -> appliquerZoom(zoomScale + ZOOM_STEP));
        btnZoomOut.setOnAction(e -> appliquerZoom(zoomScale - ZOOM_STEP));
        btnZoomReset.setOnAction(e -> appliquerZoom(1.0));

        Separator sep3 = new Separator(Orientation.VERTICAL);
        Button btnSave   = creerBoutonAction("💾 ENREGISTRER");
        Button btnLoad   = creerBoutonAction("📂 OUVRIR");
        Button btnExport = creerBoutonAction("📤 EXPORTER");
        btnSave.setStyle(styleBtn(false).replace("#4a6a8a", "#7fff00").replace("#1a2a3a", "#7fff0055"));
        btnLoad.setOnAction(e -> chargerFichier());
        btnSave.setOnAction(e -> enregistrerFichier());
        btnExport.setOnAction(e -> exporterJSON());

        Label lblZoom = new Label("100%");
        lblZoom.setId("lbl_zoom");
        lblZoom.setStyle("-fx-text-fill: #4a6a8a; -fx-font-family: 'Courier New'; -fx-font-size: 11px;");

        compteurNoeuds = new Label("Nœuds: 0  |  Arêtes: 0");
        compteurNoeuds.setStyle("-fx-text-fill: #4a6a8a; -fx-font-family: 'Courier New'; -fx-font-size: 11px;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        barre.getChildren().addAll(logo, logoSuite, sep1, btnSelect, btnConnect, btnPano,
                sep2, btnFit, btnClear, sep2b, btnZoomOut, lblZoom, btnZoomIn, btnZoomReset,
                sep3, btnSave, btnLoad, btnExport, spacer, compteurNoeuds);
        return barre;
    }

    Button creerBoutonTool(String texte, String outil) {
        Button b = new Button(texte);
        b.setStyle(styleBtn(false));
        b.setOnAction(e -> setOutil(outil));
        b.setId("btn_" + outil);
        return b;
    }

    Button creerBoutonAction(String texte) {
        Button b = new Button(texte);
        b.setStyle(styleBtn(false));
        return b;
    }

    String styleBtn(boolean actif) {
        String base = "-fx-background-color: transparent; -fx-font-family: 'Rajdhani','Arial'; -fx-font-size: 12px; -fx-font-weight: bold; -fx-cursor: hand; -fx-padding: 4 10;";
        if (actif)
            return base + "-fx-text-fill: #00d4ff; -fx-border-color: #00d4ff; -fx-border-width: 1; -fx-border-radius: 2;";
        return base + "-fx-text-fill: #4a6a8a; -fx-border-color: #1a2a3a; -fx-border-width: 1; -fx-border-radius: 2;";
    }

    // ── Panneau gauche ────────────────────────────────────────────────────────

    VBox creerPanneauGauche() {
        VBox panneau = new VBox();
        panneau.setPrefWidth(200);
        panneau.setStyle("-fx-background-color: #0b1118; -fx-border-color: #1a2a3a; -fx-border-width: 0 1 0 0;");

        Label titreEntites = creerTitrePanneau("Entités");
        GridPane grille = new GridPane();
        grille.setHgap(6); grille.setVgap(6);
        grille.setPadding(new Insets(8));

        TypeEntite[] types = TypeEntite.values();
        for (int i = 0; i < types.length; i++) {
            VBox item = creerItemEntite(types[i]);
            grille.add(item, i % 2, i / 2);
        }

        Label titreRelations = creerTitrePanneau("Type de relation");
        VBox listeRelations = new VBox(3);
        listeRelations.setPadding(new Insets(6, 8, 8, 8));
        for (TypeRelation rel : TypeRelation.values()) {
            listeRelations.getChildren().add(creerItemRelation(rel));
        }

        Separator sep = new Separator();
        sep.setStyle("-fx-background-color: #1a2a3a;");

        panneau.getChildren().addAll(titreEntites, grille, sep, titreRelations, listeRelations);
        return panneau;
    }

    Label creerTitrePanneau(String texte) {
        Label l = new Label(texte.toUpperCase());
        l.setStyle("-fx-text-fill: #4a6a8a; -fx-font-size: 10px; -fx-font-family: 'Courier New'; -fx-padding: 8 10 4 10; -fx-border-color: #1a2a3a; -fx-border-width: 0 0 1 0;");
        l.setMaxWidth(Double.MAX_VALUE);
        return l;
    }

    VBox creerItemEntite(TypeEntite type) {
        VBox item = new VBox(3);
        item.setAlignment(Pos.CENTER);
        item.setPadding(new Insets(7, 5, 7, 5));
        item.setMinWidth(80);
        item.setStyle("-fx-background-color: #0f2030; -fx-border-color: " + type.couleur + "55; " +
                "-fx-border-width: 1; -fx-border-radius: 4; -fx-cursor: hand;");

        Label icone = new Label(type.icone);
        icone.setStyle("-fx-font-size: 20px;");
        Label nom = new Label(type.label);
        nom.setStyle("-fx-text-fill: #c8d8e8; -fx-font-size: 11px; -fx-font-weight: bold;");

        item.getChildren().addAll(icone, nom);

        // Survol
        item.setOnMouseEntered(e -> item.setStyle(
                "-fx-background-color: #0f2030; -fx-border-color: " + type.couleur + "; " +
                "-fx-border-width: 1; -fx-border-radius: 4; -fx-cursor: hand; -fx-effect: dropshadow(gaussian, " + type.couleur + ", 8, 0.3, 0, 0);"));
        item.setOnMouseExited(e -> item.setStyle(
                "-fx-background-color: #0f2030; -fx-border-color: " + type.couleur + "55; " +
                "-fx-border-width: 1; -fx-border-radius: 4; -fx-cursor: hand;"));

        // Double-clic = ajouter
        item.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2) {
                double x = 100 + Math.random() * 500 - panOffsetX;
                double y = 80 + Math.random() * 350 - panOffsetY;
                ajouterNoeud(type, x, y);
            }
        });

        // Drag
        item.setOnDragDetected(e -> {
            Dragboard db = item.startDragAndDrop(TransferMode.COPY);
            ClipboardContent cc = new ClipboardContent();
            cc.putString(type.name());
            db.setContent(cc);
            e.consume();
        });

        return item;
    }

    HBox creerItemRelation(TypeRelation rel) {
        HBox item = new HBox(8);
        item.setAlignment(Pos.CENTER_LEFT);
        item.setPadding(new Insets(4, 8, 4, 8));
        item.setStyle("-fx-cursor: hand; -fx-border-radius: 3;");

        Rectangle point = new Rectangle(20, 3);
        point.setFill(Color.web(rel.couleur));
        point.setArcWidth(3); point.setArcHeight(3);

        Label lbl = new Label(rel.label);
        lbl.setStyle("-fx-text-fill: #c8d8e8; -fx-font-size: 11px; -fx-font-weight: bold;");

        item.getChildren().addAll(point, lbl);

        Runnable refresh = () -> {
            if (relationActuelle == rel) {
                item.setStyle("-fx-background-color: rgba(0,212,255,0.07); -fx-border-color: #00d4ff; -fx-border-width: 1; -fx-border-radius: 3; -fx-cursor: hand;");
                lbl.setStyle("-fx-text-fill: #00d4ff; -fx-font-size: 11px; -fx-font-weight: bold;");
            } else {
                item.setStyle("-fx-cursor: hand; -fx-border-radius: 3;");
                lbl.setStyle("-fx-text-fill: #c8d8e8; -fx-font-size: 11px; -fx-font-weight: bold;");
            }
        };
        refresh.run();

        item.setOnMouseClicked(e -> {
            relationActuelle = rel;
            // rafraîchir tous
            if (item.getParent() instanceof VBox parent) {
                parent.getChildren().forEach(c -> {
                    if (c instanceof HBox h) {
                        TypeRelation r2 = (TypeRelation) h.getUserData();
                        if (r2 != null) {
                            boolean sel = r2 == rel;
                            h.setStyle(sel ? "-fx-background-color: rgba(0,212,255,0.07); -fx-border-color: #00d4ff; -fx-border-width: 1; -fx-border-radius: 3; -fx-cursor: hand;" : "-fx-cursor: hand; -fx-border-radius: 3;");
                            ((Label)((HBox)h).getChildren().get(1)).setStyle(sel ? "-fx-text-fill: #00d4ff; -fx-font-size: 11px; -fx-font-weight: bold;" : "-fx-text-fill: #c8d8e8; -fx-font-size: 11px; -fx-font-weight: bold;");
                        }
                    }
                });
            }
            setStatut("Relation : " + rel.label);
        });
        item.setUserData(rel);

        return item;
    }

    // ── Canvas ────────────────────────────────────────────────────────────────

    Pane creerCanvas() {
        canvasPane = new Pane();
        canvasPane.setStyle("-fx-background-color: #060a0f;");
        canvasPane.setPrefSize(900, 700);

        // Grille visuelle
        Canvas grille = new Canvas(2000, 2000);
        var gc = grille.getGraphicsContext2D();
        gc.setStroke(Color.web("#00d4ff", 0.04));
        gc.setLineWidth(1);
        for (int i = 0; i < 2000; i += 40) {
            gc.strokeLine(i, 0, i, 2000);
            gc.strokeLine(0, i, 2000, i);
        }
        canvasPane.getChildren().add(grille);

        // Ligne temporaire pour connexion
        ligneTemporaire = new Line();
        ligneTemporaire.setStroke(Color.web("#7fff00"));
        ligneTemporaire.setStrokeWidth(1.5);
        ligneTemporaire.getStrokeDashArray().addAll(6d, 4d);
        ligneTemporaire.setVisible(false);
        canvasPane.getChildren().add(ligneTemporaire);

        // Drag-and-drop depuis sidebar
        canvasPane.setOnDragOver(e -> {
            if (e.getDragboard().hasString()) e.acceptTransferModes(TransferMode.COPY);
        });
        canvasPane.setOnDragDropped(e -> {
            String nom = e.getDragboard().getString();
            try {
                TypeEntite type = TypeEntite.valueOf(nom);
                ajouterNoeud(type, e.getX() - panOffsetX, e.getY() - panOffsetY);
            } catch (Exception ignored) {}
        });

        // Clic sur fond
        canvasPane.setOnMouseClicked(e -> {
            if (e.getTarget() == canvasPane || e.getTarget() == grille) {
                toutDeselectionner();
            }
        });

        // Panoramique
        canvasPane.setOnMousePressed(e -> {
            if (outilActif.equals("panoramique") && e.getButton() == MouseButton.PRIMARY) {
                panStartX = e.getSceneX() - panOffsetX;
                panStartY = e.getSceneY() - panOffsetY;
            }
        });
        canvasPane.setOnMouseDragged(e -> {
            if (outilActif.equals("panoramique") && e.getButton() == MouseButton.PRIMARY) {
                panOffsetX = e.getSceneX() - panStartX;
                panOffsetY = e.getSceneY() - panStartY;
                vues.values().forEach(v -> {
                    v.setLayoutX(v.noeud.x + panOffsetX);
                    v.setLayoutY(v.noeud.y + panOffsetY);
                });
                rafraichirAretes();
            }
            if (outilActif.equals("connecter") && sourceConnexion != null) {
                ligneTemporaire.setEndX(e.getX());
                ligneTemporaire.setEndY(e.getY());
            }
        });

        // Zoom molette
        canvasPane.setOnScroll(e -> {
            if (e.getDeltaY() > 0) appliquerZoom(zoomScale + ZOOM_STEP);
            else                   appliquerZoom(zoomScale - ZOOM_STEP);
            e.consume();
        });

        ScrollPane scroll = new ScrollPane(canvasPane);
        scroll.setStyle("-fx-background-color: #060a0f; -fx-background: #060a0f;");
        scroll.setFitToWidth(true);
        scroll.setFitToHeight(true);
        scroll.setPannable(false);
        return canvasPane;
    }

    // ── Inspecteur ────────────────────────────────────────────────────────────

    VBox creerInspecteur() {
        VBox panneau = new VBox();
        panneau.setPrefWidth(220);
        panneau.setStyle("-fx-background-color: #0b1118; -fx-border-color: #1a2a3a; -fx-border-width: 0 0 0 1;");

        Label titre = creerTitrePanneau("Inspecteur");

        inspecteurContenu = new VBox(8);
        inspecteurContenu.setPadding(new Insets(14));
        montrerInspecteurVide();

        ScrollPane scroll = new ScrollPane(inspecteurContenu);
        scroll.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        scroll.setFitToWidth(true);
        VBox.setVgrow(scroll, Priority.ALWAYS);

        panneau.getChildren().addAll(titre, scroll);
        return panneau;
    }

    void montrerInspecteurVide() {
        inspecteurContenu.getChildren().clear();
        Label ico = new Label("🔍");
        ico.setStyle("-fx-font-size: 30px; -fx-opacity: 0.3;");
        ico.setMaxWidth(Double.MAX_VALUE);
        ico.setAlignment(Pos.CENTER);
        Label msg = new Label("Sélectionne un nœud\nou une arête pour\nafficher ses propriétés.");
        msg.setStyle("-fx-text-fill: #4a6a8a; -fx-font-size: 12px; -fx-text-alignment: center;");
        msg.setMaxWidth(Double.MAX_VALUE);
        msg.setAlignment(Pos.CENTER);
        inspecteurContenu.getChildren().addAll(ico, msg);
    }

    void montrerInspecteurNoeud(Noeud n) {
        inspecteurContenu.getChildren().clear();

        ajouterPropriete("Type", n.type.icone + "  " + n.type.label.toUpperCase(), n.type.couleur);

        // Label éditable
        Label lblLabel = new Label("LABEL");
        lblLabel.setStyle("-fx-text-fill: #4a6a8a; -fx-font-size: 9px; -fx-font-family: 'Courier New';");
        TextField champLabel = new TextField(n.label);
        champLabel.setStyle("-fx-background-color: rgba(255,255,255,0.03); -fx-border-color: #1a2a3a; -fx-text-fill: #c8d8e8; -fx-font-family: 'Courier New'; -fx-font-size: 12px; -fx-padding: 5 7;");
        champLabel.textProperty().addListener((obs, old, val) -> {
            n.label = val;
            VueNoeud v = vues.get(n.id);
            if (v != null) v.mettreAJourLabel();
        });

        // URL image si applicable
        if (n.type == TypeEntite.IMAGE) {
            Label lblUrl = new Label("URL IMAGE");
            lblUrl.setStyle("-fx-text-fill: #4a6a8a; -fx-font-size: 9px; -fx-font-family: 'Courier New';");
            TextField champUrl = new TextField(n.urlImage);
            champUrl.setPromptText("https://…");
            champUrl.setStyle("-fx-background-color: rgba(255,255,255,0.03); -fx-border-color: #1a2a3a; -fx-text-fill: #c8d8e8; -fx-font-family: 'Courier New'; -fx-font-size: 11px; -fx-padding: 5 7;");
            champUrl.textProperty().addListener((obs, old, val) -> {
                n.urlImage = val;
                VueNoeud v = vues.get(n.id);
                if (v != null) v.mettreAJourImage();
            });
            inspecteurContenu.getChildren().addAll(lblLabel, champLabel, lblUrl, champUrl);
        } else {
            inspecteurContenu.getChildren().addAll(lblLabel, champLabel);
        }

        int nbConnexions = (int) aretes.stream().filter(a -> a.source == n || a.cible == n).count();
        ajouterPropriete("Connexions", String.valueOf(nbConnexions), "#00d4ff");

        Button btnConnecter = creerBoutonInspecteur("⟶ Connecter", "#7fff00");
        btnConnecter.setOnAction(e -> demarrerConnexionDepuis(n));

        Button btnSupprimer = creerBoutonInspecteur("✕ Supprimer", "#ff4444");
        btnSupprimer.setOnAction(e -> supprimerNoeud(n));

        inspecteurContenu.getChildren().addAll(btnConnecter, btnSupprimer);
    }

    void montrerInspecteurArete(Arete a) {
        inspecteurContenu.getChildren().clear();
        ajouterPropriete("Relation", a.type.label, a.type.couleur);
        ajouterPropriete("Source", a.source.type.icone + " " + a.source.label, "#c8d8e8");
        ajouterPropriete("Cible", a.cible.type.icone + " " + a.cible.label, "#c8d8e8");

        Button btnSupprimer = creerBoutonInspecteur("✕ Supprimer", "#ff4444");
        btnSupprimer.setOnAction(e -> supprimerArete(a));
        inspecteurContenu.getChildren().add(btnSupprimer);
    }

    void ajouterPropriete(String nom, String valeur, String couleur) {
        Label lNom = new Label(nom.toUpperCase());
        lNom.setStyle("-fx-text-fill: #4a6a8a; -fx-font-size: 9px; -fx-font-family: 'Courier New';");
        Label lVal = new Label(valeur);
        lVal.setStyle("-fx-text-fill: " + couleur + "; -fx-font-family: 'Courier New'; -fx-font-size: 12px; -fx-wrap-text: true;");
        VBox boite = new VBox(2, lNom, lVal);
        boite.setStyle("-fx-padding: 6 0; -fx-border-color: #1a2a3a; -fx-border-width: 0 0 1 0;");
        inspecteurContenu.getChildren().add(boite);
    }

    Button creerBoutonInspecteur(String texte, String couleur) {
        Button b = new Button(texte);
        b.setMaxWidth(Double.MAX_VALUE);
        b.setStyle("-fx-background-color: transparent; -fx-border-color: " + couleur + "; -fx-text-fill: " + couleur + ";" +
                "-fx-font-family: 'Courier New'; -fx-font-size: 12px; -fx-font-weight: bold; -fx-cursor: hand; -fx-padding: 5 0;");
        b.setOnMouseEntered(e -> b.setStyle("-fx-background-color: " + couleur + "18; -fx-border-color: " + couleur + "; -fx-text-fill: " + couleur + ";" +
                "-fx-font-family: 'Courier New'; -fx-font-size: 12px; -fx-font-weight: bold; -fx-cursor: hand; -fx-padding: 5 0;"));
        b.setOnMouseExited(e -> b.setStyle("-fx-background-color: transparent; -fx-border-color: " + couleur + "; -fx-text-fill: " + couleur + ";" +
                "-fx-font-family: 'Courier New'; -fx-font-size: 12px; -fx-font-weight: bold; -fx-cursor: hand; -fx-padding: 5 0;"));
        return b;
    }

    // ── Barre de statut ───────────────────────────────────────────────────────

    HBox creerBarreStatut() {
        HBox barre = new HBox(16);
        barre.setPadding(new Insets(3, 12, 3, 12));
        barre.setAlignment(Pos.CENTER_LEFT);
        barre.setStyle("-fx-background-color: #0b1118; -fx-border-color: #1a2a3a; -fx-border-width: 1 0 0 0;");

        Label point = new Label("●");
        point.setStyle("-fx-text-fill: #7fff00; -fx-font-size: 10px;");

        Label pret = new Label("PRÊT");
        pret.setStyle("-fx-text-fill: #4a6a8a; -fx-font-size: 10px; -fx-font-family: 'Courier New';");

        etiquetteStatut = new Label("");
        etiquetteStatut.setStyle("-fx-text-fill: #00d4ff; -fx-font-size: 10px; -fx-font-family: 'Courier New';");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label aide = new Label("Suppr: effacer  |  S: sélectionner  |  C: connecter  |  P: panoramique  |  Molette: zoom  |  Ctrl+Z: annuler  |  Ctrl+0: zoom 100%  |  Échap: annuler");
        aide.setStyle("-fx-text-fill: #2a4a6a; -fx-font-size: 10px; -fx-font-family: 'Courier New';");

        barre.getChildren().addAll(point, pret, etiquetteStatut, spacer, aide);
        return barre;
    }

    // ── Nœuds ─────────────────────────────────────────────────────────────────

    Noeud ajouterNoeud(TypeEntite type, double x, double y) {
        Noeud n = new Noeud(type, x, y);
        noeuds.add(n);
        VueNoeud vue = new VueNoeud(n);
        vues.put(n.id, vue);
        canvasPane.getChildren().add(vue);
        vue.setLayoutX(x + panOffsetX);
        vue.setLayoutY(y + panOffsetY);
        // Monter au-dessus de la ligne temporaire
        vue.toFront();
        mettreAJourCompteurs();
        setStatut("Nœud ajouté : " + type.label);
        // Enregistrer pour Ctrl+Z
        historiqueUndo.push(() -> supprimerNoeudSansUndo(n));
        return n;
    }

    void supprimerNoeudSansUndo(Noeud n) {
        List<Arete> aSupprimer = aretes.stream()
                .filter(a -> a.source == n || a.cible == n).toList();
        aSupprimer.forEach(this::supprimerAreteSansUndo);
        VueNoeud vue = vues.remove(n.id);
        if (vue != null) canvasPane.getChildren().remove(vue);
        noeuds.remove(n);
        if (noeudSelectionne == n) { noeudSelectionne = null; montrerInspecteurVide(); }
        mettreAJourCompteurs();
    }

    void supprimerAreteSansUndo(Arete a) {
        canvasPane.getChildren().removeIf(n -> n instanceof VueArete va && va.arete == a);
        aretes.remove(a);
        if (areteSelectionnee == a) { areteSelectionnee = null; montrerInspecteurVide(); }
        mettreAJourCompteurs();
    }

    void appliquerZoom(double nouveauZoom) {
        zoomScale = Math.max(ZOOM_MIN, Math.min(ZOOM_MAX, nouveauZoom));
        canvasPane.setScaleX(zoomScale);
        canvasPane.setScaleY(zoomScale);
        // Mettre à jour le label de zoom dans la barre d'outils
        if (canvasPane.getScene() != null) {
            Node lbl = canvasPane.getScene().lookup("#lbl_zoom");
            if (lbl instanceof Label l) l.setText(Math.round(zoomScale * 100) + "%");
        }
        setStatut("Zoom : " + Math.round(zoomScale * 100) + "%");
    }

    void supprimerNoeud(Noeud n) {
        // Supprimer arêtes liées
        List<Arete> aSupprimer = aretes.stream()
                .filter(a -> a.source == n || a.cible == n).toList();
        aSupprimer.forEach(this::supprimerArete);
        // Supprimer vue
        VueNoeud vue = vues.remove(n.id);
        if (vue != null) canvasPane.getChildren().remove(vue);
        noeuds.remove(n);
        if (noeudSelectionne == n) { noeudSelectionne = null; montrerInspecteurVide(); }
        mettreAJourCompteurs();
    }

    // ── Arêtes ────────────────────────────────────────────────────────────────

    Arete ajouterArete(Noeud source, Noeud cible, TypeRelation type) {
        if (source == cible) return null;
        boolean existe = aretes.stream().anyMatch(a -> a.source == source && a.cible == cible);
        if (existe) return null;
        Arete a = new Arete(source, cible, type);
        aretes.add(a);
        VueArete vue = new VueArete(a);
        canvasPane.getChildren().add(0, vue); // derrière les nœuds (index 0 = fond, mais après la grille)
        // En fait ajouter après grille (index 1) et avant nœuds
        canvasPane.getChildren().remove(vue);
        canvasPane.getChildren().add(2, vue); // après grille(0) et ligne temp(1)
        mettreAJourCompteurs();
        // Enregistrer pour Ctrl+Z
        historiqueUndo.push(() -> supprimerAreteSansUndo(a));
        return a;
    }

    void supprimerArete(Arete a) {
        canvasPane.getChildren().removeIf(n -> n instanceof VueArete va && va.arete == a);
        aretes.remove(a);
        if (areteSelectionnee == a) { areteSelectionnee = null; montrerInspecteurVide(); }
        mettreAJourCompteurs();
    }

    void rafraichirAretes() {
        canvasPane.getChildren().stream()
                .filter(n -> n instanceof VueArete)
                .forEach(n -> ((VueArete) n).mettreAJour());
    }

    // ── Connexion ─────────────────────────────────────────────────────────────

    void demarrerConnexionDepuis(Noeud n) {
        setOutil("connecter");
        sourceConnexion = n;
        vues.get(n.id).marquerSource(true);
        VueNoeud vue = vues.get(n.id);
        double cx = vue.getLayoutX() + vue.getWidth() / 2;
        double cy = vue.getLayoutY() + vue.getHeight() / 2;
        ligneTemporaire.setStartX(cx); ligneTemporaire.setStartY(cy);
        ligneTemporaire.setEndX(cx);   ligneTemporaire.setEndY(cy);
        ligneTemporaire.setVisible(true);
        setStatut("Cliquez sur un nœud cible…");
    }

    void annulerConnexion() {
        if (sourceConnexion != null) {
            VueNoeud v = vues.get(sourceConnexion.id);
            if (v != null) v.marquerSource(false);
            sourceConnexion = null;
        }
        ligneTemporaire.setVisible(false);
    }

    // ── Sélection ─────────────────────────────────────────────────────────────

    void selectionnerNoeud(Noeud n) {
        toutDeselectionner();
        noeudSelectionne = n;
        vues.get(n.id).selectionner(true);
        montrerInspecteurNoeud(n);
    }

    void selectionnerArete(Arete a) {
        toutDeselectionner();
        areteSelectionnee = a;
        canvasPane.getChildren().stream()
                .filter(c -> c instanceof VueArete va && va.arete == a)
                .forEach(c -> ((VueArete) c).selectionner(true));
        montrerInspecteurArete(a);
    }

    void toutDeselectionner() {
        vues.values().forEach(v -> v.selectionner(false));
        canvasPane.getChildren().stream()
                .filter(c -> c instanceof VueArete)
                .forEach(c -> ((VueArete) c).selectionner(false));
        noeudSelectionne = null; areteSelectionnee = null;
        montrerInspecteurVide();
    }

    // ── Utilitaires ───────────────────────────────────────────────────────────

    void setOutil(String outil) {
        outilActif = outil;
        if (!outil.equals("connecter")) annulerConnexion();
        canvasPane.setCursor(switch(outil) {
            case "connecter"  -> Cursor.CROSSHAIR;
            case "panoramique"-> Cursor.OPEN_HAND;
            default           -> Cursor.DEFAULT;
        });
        // Mettre à jour boutons
        List.of("selectionner","connecter","panoramique").forEach(o -> {
            if (canvasPane.getScene() != null) {
                Node b = canvasPane.getScene().lookup("#btn_" + o);
                if (b instanceof Button btn) btn.setStyle(styleBtn(o.equals(outil)));
            }
        });
        etiquetteStatut.setText("OUTIL : " + outil.toUpperCase());
    }

    void ajusterVue() {
        panOffsetX = 0; panOffsetY = 0;
        vues.forEach((id, v) -> {
            v.setLayoutX(v.noeud.x);
            v.setLayoutY(v.noeud.y);
        });
        rafraichirAretes();
    }

    void viderGraphe() {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Vider le graphe");
        confirm.setHeaderText(null);
        confirm.setContentText("Vider tout le graphe ?");
        confirm.showAndWait().ifPresent(r -> {
            if (r == ButtonType.OK) {
                canvasPane.getChildren().removeIf(c -> c instanceof VueNoeud || c instanceof VueArete);
                noeuds.clear(); aretes.clear(); vues.clear();
                noeudSelectionne = null; areteSelectionnee = null;
                montrerInspecteurVide();
                mettreAJourCompteurs();
            }
        });
    }

    void mettreAJourCompteurs() {
        compteurNoeuds.setText("Nœuds: " + noeuds.size() + "  |  Arêtes: " + aretes.size());
    }

    void setStatut(String msg) {
        etiquetteStatut.setText(msg);
    }

    void gererTouche(KeyEvent e) {
        switch (e.getCode()) {
            case DELETE, BACK_SPACE -> {
                if (noeudSelectionne != null) supprimerNoeud(noeudSelectionne);
                else if (areteSelectionnee != null) supprimerArete(areteSelectionnee);
            }
            case Z -> {
                if (e.isControlDown()) {
                    if (!historiqueUndo.isEmpty()) {
                        historiqueUndo.pop().annuler();
                        setStatut("Annulé (Ctrl+Z)");
                    } else {
                        setStatut("Rien à annuler.");
                    }
                }
            }
            case ADD, PLUS, EQUALS -> {
                if (e.isControlDown() || !e.isShortcutDown()) appliquerZoom(zoomScale + ZOOM_STEP);
            }
            case SUBTRACT, MINUS -> {
                if (e.isControlDown() || !e.isShortcutDown()) appliquerZoom(zoomScale - ZOOM_STEP);
            }
            case DIGIT0 -> { if (e.isControlDown()) appliquerZoom(1.0); }
            case S -> { if (e.isControlDown()) enregistrerFichier(); else setOutil("selectionner"); }
            case O -> { if (e.isControlDown()) chargerFichier(); }
            case C -> setOutil("connecter");
            case P -> setOutil("panoramique");
            case ESCAPE -> { annulerConnexion(); setOutil("selectionner"); }
        }
    }

    // ── Sauvegarde / Chargement ───────────────────────────────────────────────

    File fichierCourant = null;

    void enregistrerFichier() {
        if (fichierCourant == null) {
            FileChooser fc = new FileChooser();
            fc.setTitle("Enregistrer le graphe");
            fc.setInitialFileName("enquete.nxm");
            fc.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("NexusMap (*.nxm)", "*.nxm"),
                new FileChooser.ExtensionFilter("JSON (*.json)", "*.json")
            );
            fichierCourant = fc.showSaveDialog(fenetrePrincipale);
        }
        if (fichierCourant == null) return;
        try {
            String json = serialiserJSON();
            Files.writeString(fichierCourant.toPath(), json, StandardCharsets.UTF_8);
            fenetrePrincipale.setTitle("NexusMap — " + fichierCourant.getName());
            setStatut("✔ Enregistré : " + fichierCourant.getName());
        } catch (IOException ex) {
            afficherErreur("Erreur d'enregistrement", ex.getMessage());
        }
    }

    void chargerFichier() {
        FileChooser fc = new FileChooser();
        fc.setTitle("Ouvrir un graphe");
        fc.getExtensionFilters().addAll(
            new FileChooser.ExtensionFilter("NexusMap (*.nxm)", "*.nxm"),
            new FileChooser.ExtensionFilter("JSON (*.json)", "*.json"),
            new FileChooser.ExtensionFilter("Tous les fichiers", "*.*")
        );
        File f = fc.showOpenDialog(fenetrePrincipale);
        if (f == null) return;
        try {
            String json = Files.readString(f.toPath(), StandardCharsets.UTF_8);
            // Vider avant
            canvasPane.getChildren().removeIf(c -> c instanceof VueNoeud || c instanceof VueArete);
            noeuds.clear(); aretes.clear(); vues.clear();
            noeudSelectionne = null; areteSelectionnee = null;
            montrerInspecteurVide();
            // Charger
            deserialiserJSON(json);
            fichierCourant = f;
            fenetrePrincipale.setTitle("NexusMap — " + f.getName());
            mettreAJourCompteurs();
            setStatut("✔ Ouvert : " + f.getName());
        } catch (Exception ex) {
            afficherErreur("Erreur de chargement", ex.getMessage());
        }
    }

    void exporterJSON() {
        FileChooser fc = new FileChooser();
        fc.setTitle("Exporter en JSON");
        fc.setInitialFileName("graphe_export.json");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON (*.json)", "*.json"));
        File f = fc.showSaveDialog(fenetrePrincipale);
        if (f == null) return;
        try {
            Files.writeString(f.toPath(), serialiserJSON(), StandardCharsets.UTF_8);
            setStatut("✔ Exporté : " + f.getName());
        } catch (IOException ex) {
            afficherErreur("Erreur d'export", ex.getMessage());
        }
    }

    // ── Sérialisation JSON maison (sans dépendance) ───────────────────────────

    String serialiserJSON() {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n  \"version\": 1,\n");
        sb.append("  \"noeuds\": [\n");
        for (int i = 0; i < noeuds.size(); i++) {
            Noeud n = noeuds.get(i);
            sb.append("    {");
            sb.append("\"id\":").append(jsonStr(n.id)).append(",");
            sb.append("\"type\":").append(jsonStr(n.type.name())).append(",");
            sb.append("\"label\":").append(jsonStr(n.label)).append(",");
            sb.append("\"x\":").append(n.x).append(",");
            sb.append("\"y\":").append(n.y).append(",");
            sb.append("\"urlImage\":").append(jsonStr(n.urlImage));
            sb.append("}");
            if (i < noeuds.size() - 1) sb.append(",");
            sb.append("\n");
        }
        sb.append("  ],\n  \"aretes\": [\n");
        for (int i = 0; i < aretes.size(); i++) {
            Arete a = aretes.get(i);
            sb.append("    {");
            sb.append("\"id\":").append(jsonStr(a.id)).append(",");
            sb.append("\"source\":").append(jsonStr(a.source.id)).append(",");
            sb.append("\"cible\":").append(jsonStr(a.cible.id)).append(",");
            sb.append("\"type\":").append(jsonStr(a.type.name()));
            sb.append("}");
            if (i < aretes.size() - 1) sb.append(",");
            sb.append("\n");
        }
        sb.append("  ]\n}");
        return sb.toString();
    }

    void deserialiserJSON(String json) throws Exception {
        String noeudsBloc = extraireBloc(json, "\"noeuds\"");
        List<Map<String,String>> noeudsData = parserTableau(noeudsBloc);
        // Map: id-sauvegardé → Noeud recréé
        Map<String, Noeud> parId = new HashMap<>();
        for (Map<String,String> d : noeudsData) {
            TypeEntite type = TypeEntite.valueOf(d.get("type"));
            double x = Double.parseDouble(d.get("x"));
            double y = Double.parseDouble(d.get("y"));
            Noeud n = ajouterNoeud(type, x, y);
            n.label = d.getOrDefault("label", n.label);
            n.urlImage = d.getOrDefault("urlImage", "");
            VueNoeud v = vues.get(n.id);
            if (v != null) {
                v.mettreAJourLabel();
                if (!n.urlImage.isEmpty()) v.mettreAJourImage();
            }
            parId.put(d.get("id"), n);
        }
        // Arêtes
        String aretesBloc = extraireBloc(json, "\"aretes\"");
        List<Map<String,String>> aretesData = parserTableau(aretesBloc);
        for (Map<String,String> d : aretesData) {
            Noeud src = parId.get(d.get("source"));
            Noeud cib = parId.get(d.get("cible"));
            TypeRelation rel = TypeRelation.valueOf(d.get("type"));
            if (src != null && cib != null) ajouterArete(src, cib, rel);
        }
    }

    String extraireBloc(String json, String cle) {
        int idx = json.indexOf(cle);
        if (idx < 0) return "[]";
        int debut = json.indexOf('[', idx);
        if (debut < 0) return "[]";
        int profondeur = 0; int i = debut;
        for (; i < json.length(); i++) {
            if (json.charAt(i) == '[') profondeur++;
            else if (json.charAt(i) == ']') { profondeur--; if (profondeur == 0) break; }
        }
        return json.substring(debut, i + 1);
    }

    List<Map<String,String>> parserTableau(String tableau) {
        List<Map<String,String>> result = new ArrayList<>();
        int i = 0;
        while (i < tableau.length()) {
            int debut = tableau.indexOf('{', i);
            if (debut < 0) break;
            int fin = tableau.indexOf('}', debut);
            if (fin < 0) break;
            String objet = tableau.substring(debut + 1, fin);
            result.add(parserObjet(objet));
            i = fin + 1;
        }
        return result;
    }

    Map<String,String> parserObjet(String objet) {
        Map<String,String> map = new LinkedHashMap<>();
        // Extrait les paires "clé":"valeur" ou "clé":nombre
        int i = 0;
        while (i < objet.length()) {
            // Trouver clé
            int kd = objet.indexOf('"', i); if (kd < 0) break;
            int kf = objet.indexOf('"', kd + 1); if (kf < 0) break;
            String cle = objet.substring(kd + 1, kf);
            int col = objet.indexOf(':', kf); if (col < 0) break;
            // Trouver valeur
            int vd = col + 1;
            while (vd < objet.length() && objet.charAt(vd) == ' ') vd++;
            String val;
            if (vd < objet.length() && objet.charAt(vd) == '"') {
                // valeur string
                int vf = vd + 1;
                while (vf < objet.length()) {
                    if (objet.charAt(vf) == '"' && objet.charAt(vf - 1) != '\\') break;
                    vf++;
                }
                val = objet.substring(vd + 1, vf)
                        .replace("\\\"", "\"").replace("\\\\", "\\").replace("\\n", "\n");
                i = vf + 1;
            } else {
                // valeur nombre/autre : jusqu'à , ou fin
                int vf = vd;
                while (vf < objet.length() && objet.charAt(vf) != ',' && objet.charAt(vf) != '}') vf++;
                val = objet.substring(vd, vf).trim();
                i = vf + 1;
            }
            map.put(cle, val);
        }
        return map;
    }

    String jsonStr(String s) {
        if (s == null) return "\"\"";
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
    }

    void afficherErreur(String titre, String msg) {
        Alert a = new Alert(Alert.AlertType.ERROR);
        a.setTitle(titre); a.setHeaderText(null); a.setContentText(msg);
        a.showAndWait();
    }

    // ── Démo ──────────────────────────────────────────────────────────────────

    void chargerDemo() {
        Noeud p  = ajouterNoeud(TypeEntite.PERSONNE,  80,  80);  p.label = "Thomas L.";     vues.get(p.id).mettreAJourLabel();
        Noeud tw = ajouterNoeud(TypeEntite.COMPTE,   290,  40);  tw.label = "@thom_l";      vues.get(tw.id).mettreAJourLabel();
        Noeud em = ajouterNoeud(TypeEntite.EMAIL,    290, 180);  em.label = "thom@mail.io"; vues.get(em.id).mettreAJourLabel();
        Noeud ip = ajouterNoeud(TypeEntite.IP,       500,  80);  ip.label = "185.24.7.12";  vues.get(ip.id).mettreAJourLabel();
        Noeud dm = ajouterNoeud(TypeEntite.DOMAINE,  500, 220);  dm.label = "shadyhost.io"; vues.get(dm.id).mettreAJourLabel();
        Noeud lo = ajouterNoeud(TypeEntite.LIEU,     700, 140);  lo.label = "48.85, 2.35";  vues.get(lo.id).mettreAJourLabel();
        Noeud im = ajouterNoeud(TypeEntite.IMAGE,     80, 300);
        Noeud og = ajouterNoeud(TypeEntite.ORG,      320, 320);  og.label = "DarkNet LLC";  vues.get(og.id).mettreAJourLabel();

        ajouterArete(p, tw, TypeRelation.POSSESSION);
        ajouterArete(p, em, TypeRelation.POSSESSION);
        ajouterArete(em, ip, TypeRelation.RESOLUTION);
        ajouterArete(ip, dm, TypeRelation.LIEN);
        ajouterArete(dm, lo, TypeRelation.RESOLUTION);
        ajouterArete(p, og, TypeRelation.MEMBRE);
        ajouterArete(im, p, TypeRelation.LIEN);
    }

    // ── Vues internes ─────────────────────────────────────────────────────────

    class VueNoeud extends VBox {
        final Noeud noeud;
        Label lblLabel;
        boolean selectionne = false;
        double dragSX, dragSY, dragNX, dragNY;

        VueNoeud(Noeud n) {
            this.noeud = n;
            setAlignment(Pos.CENTER);
            setPadding(new Insets(8, 10, 8, 10));
            setMinWidth(90); setMaxWidth(120);
            mettreAJourStyle();

            Label icone = new Label(n.type.icone);
            icone.setStyle("-fx-font-size: 24px;");

            lblLabel = new Label(n.label);
            lblLabel.setStyle("-fx-text-fill: #c8d8e8; -fx-font-size: 11px; -fx-font-weight: bold; -fx-wrap-text: true; -fx-text-alignment: center;");
            lblLabel.setMaxWidth(110);

            Label type = new Label(n.type.label.toUpperCase());
            type.setStyle("-fx-text-fill: #4a6a8a; -fx-font-size: 9px; -fx-font-family: 'Courier New';");

            getChildren().addAll(icone, lblLabel, type);

            // Drag du nœud
            setOnMousePressed(e -> {
                if (outilActif.equals("selectionner") && e.getButton() == MouseButton.PRIMARY) {
                    dragSX = e.getSceneX(); dragSY = e.getSceneY();
                    dragNX = noeud.x;       dragNY = noeud.y;
                    toFront();
                }
            });
            setOnMouseDragged(e -> {
                if (outilActif.equals("selectionner") && e.getButton() == MouseButton.PRIMARY) {
                    double dx = e.getSceneX() - dragSX;
                    double dy = e.getSceneY() - dragSY;
                    noeud.x = dragNX + dx;
                    noeud.y = dragNY + dy;
                    setLayoutX(noeud.x + panOffsetX);
                    setLayoutY(noeud.y + panOffsetY);
                    rafraichirAretes();
                }
            });

            // Clic
            setOnMouseClicked(e -> {
                if (e.getButton() == MouseButton.PRIMARY) {
                    if (outilActif.equals("connecter")) {
                        if (sourceConnexion == null) {
                            demarrerConnexionDepuis(noeud);
                        } else if (sourceConnexion != noeud) {
                            ajouterArete(sourceConnexion, noeud, relationActuelle);
                            VueNoeud vs = vues.get(sourceConnexion.id);
                            if (vs != null) vs.marquerSource(false);
                            sourceConnexion = noeud;
                            marquerSource(true);
                            VueNoeud vThis = vues.get(noeud.id);
                            double cx = vThis.getLayoutX() + vThis.getWidth() / 2;
                            double cy = vThis.getLayoutY() + vThis.getHeight() / 2;
                            ligneTemporaire.setStartX(cx); ligneTemporaire.setStartY(cy);
                            setStatut("Connecté ! Cliquez sur le prochain nœud ou appuyez sur Échap.");
                        }
                    } else {
                        selectionnerNoeud(noeud);
                    }
                    e.consume();
                }
            });

            // Survol
            setOnMouseEntered(e -> {
                if (!selectionne)
                    setStyle(getStyle() + " -fx-effect: dropshadow(gaussian, " + n.type.couleur + ", 14, 0.35, 0, 0);");
                setCursor(outilActif.equals("connecter") ? Cursor.CROSSHAIR : Cursor.MOVE);
            });
            setOnMouseExited(e -> { if (!selectionne) mettreAJourStyle(); });
        }

        void mettreAJourLabel() {
            lblLabel.setText(noeud.label);
        }

        void mettreAJourImage() {
            // Mettre à jour image si type IMAGE
            getChildren().removeIf(c -> c instanceof ImageView);
            if (!noeud.urlImage.isEmpty()) {
                try {
                    ImageView iv = new ImageView(new Image(noeud.urlImage, 60, 45, true, true));
                    iv.setStyle("-fx-border-color: #1a2a3a;");
                    getChildren().add(0, iv);
                } catch (Exception ignored) {}
            }
        }

        void mettreAJourStyle() {
            setStyle("-fx-background-color: #0f2030; -fx-border-color: " + noeud.type.couleur + "55; " +
                    "-fx-border-width: 1; -fx-border-radius: 6; -fx-background-radius: 6; -fx-cursor: hand;");
        }

        void selectionner(boolean v) {
            selectionne = v;
            if (v)
                setStyle("-fx-background-color: #0f2030; -fx-border-color: " + noeud.type.couleur + "; " +
                        "-fx-border-width: 2; -fx-border-radius: 6; -fx-background-radius: 6; " +
                        "-fx-effect: dropshadow(gaussian, " + noeud.type.couleur + ", 20, 0.5, 0, 0);");
            else mettreAJourStyle();
        }

        void marquerSource(boolean v) {
            if (v)
                setStyle("-fx-background-color: #0f2030; -fx-border-color: #7fff00; " +
                        "-fx-border-width: 2; -fx-border-radius: 6; -fx-background-radius: 6; " +
                        "-fx-effect: dropshadow(gaussian, #7fff00, 20, 0.5, 0, 0);");
            else mettreAJourStyle();
        }
    }

    class VueArete extends javafx.scene.Group {
        final Arete arete;
        final CubicCurve courbe;
        final Polygon fleche;
        final Text etiquette;
        boolean selectionne = false;

        VueArete(Arete a) {
            this.arete = a;
            Color coul = Color.web(a.type.couleur);

            courbe = new CubicCurve();
            courbe.setFill(Color.TRANSPARENT);
            courbe.setStroke(coul);
            courbe.setStrokeWidth(1.5);

            fleche = new Polygon(0, 0, -9, -4, -9, 4);
            fleche.setFill(coul);

            etiquette = new Text(a.type.label);
            etiquette.setFill(Color.web("#4a6a8a"));
            etiquette.setFont(Font.font("Courier New", 9));

            getChildren().addAll(courbe, fleche, etiquette);

            // Clic sur arête
            courbe.setOnMouseClicked(e -> { selectionnerArete(a); e.consume(); });
            courbe.setOnMouseEntered(e -> { if (!selectionne) courbe.setStrokeWidth(3); setCursor(Cursor.HAND); });
            courbe.setOnMouseExited(e -> { if (!selectionne) courbe.setStrokeWidth(1.5); });

            mettreAJour();
        }

        void mettreAJour() {
            VueNoeud vs = vues.get(arete.source.id);
            VueNoeud vc = vues.get(arete.cible.id);
            if (vs == null || vc == null) return;

            double x1 = vs.getLayoutX() + vs.getWidth() / 2;
            double y1 = vs.getLayoutY() + vs.getHeight() / 2;
            double x2 = vc.getLayoutX() + vc.getWidth() / 2;
            double y2 = vc.getLayoutY() + vc.getHeight() / 2;
            double dx = x2 - x1, dy = y2 - y1;

            courbe.setStartX(x1); courbe.setStartY(y1);
            courbe.setControlX1(x1 + dx * 0.4); courbe.setControlY1(y1);
            courbe.setControlX2(x2 - dx * 0.4); courbe.setControlY2(y2);
            courbe.setEndX(x2); courbe.setEndY(y2);

            // Flèche au bout
            double angle = Math.toDegrees(Math.atan2(y2 - courbe.getControlY2(), x2 - courbe.getControlX2()));
            fleche.setLayoutX(x2); fleche.setLayoutY(y2);
            fleche.setRotate(angle);

            etiquette.setX((x1 + x2) / 2 - etiquette.getLayoutBounds().getWidth() / 2);
            etiquette.setY((y1 + y2) / 2 - 6);
        }

        void selectionner(boolean v) {
            selectionne = v;
            courbe.setStrokeWidth(v ? 3 : 1.5);
            courbe.setOpacity(v ? 1.0 : 0.85);
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
