#!/bin/bash
set -e

echo "============================================"
echo " NexusMap Builder"
echo "============================================"
echo ""

# ── Chercher JavaFX SDK ──────────────────────
FX=""
for DIR in \
    "/usr/lib/jvm/openjfx" \
    "$HOME/javafx-sdk-21/lib" \
    "$HOME/javafx-sdk-22/lib" \
    "$HOME/javafx-sdk-23/lib" \
    "/opt/javafx-sdk-21/lib" \
    "/usr/local/javafx-sdk-21/lib" \
    "$HOME/Downloads/javafx-sdk-21/lib"
do
    if [ -d "$DIR" ]; then
        FX="$DIR"
        break
    fi
done

if [ -z "$FX" ]; then
    echo "[ERREUR] JavaFX SDK introuvable."
    echo ""
    echo "Télécharge-le sur : https://gluonhq.com/products/javafx/"
    echo "Dézippe-le dans   : ~/javafx-sdk-21/"
    echo ""
    exit 1
fi
echo "[OK] JavaFX SDK : $FX"

# ── Vérifier javac ───────────────────────────
if ! command -v javac &> /dev/null; then
    echo "[ERREUR] javac introuvable."
    echo "Installe le JDK :"
    echo "  Mac   : brew install temurin"
    echo "  Linux : sudo apt install default-jdk"
    exit 1
fi
echo "[OK] javac : $(javac --version)"

# ── Créer les dossiers ───────────────────────
mkdir -p out

# ── Compiler ─────────────────────────────────
echo ""
echo "Compilation en cours..."
javac --module-path "$FX" --add-modules javafx.controls,javafx.fxml \
      -d out osint/NexusMap.java

echo "[OK] Compilation réussie."

# ── Créer le JAR ─────────────────────────────
echo ""
echo "Création du JAR..."
echo "Main-Class: osint.NexusMap" > manifest.txt
jar cfm NexusMap.jar manifest.txt -C out .
rm manifest.txt

echo "[OK] NexusMap.jar créé !"

# ── Créer le lanceur ─────────────────────────
cat > lancer_nexusmap.sh << EOF
#!/bin/bash
java --module-path "$FX" --add-modules javafx.controls,javafx.fxml -jar NexusMap.jar
EOF
chmod +x lancer_nexusmap.sh

echo "[OK] Lanceur créé : lancer_nexusmap.sh"
echo ""
echo "============================================"
echo " Terminé ! Lance NexusMap avec :"
echo "   ./lancer_nexusmap.sh"
echo "============================================"
