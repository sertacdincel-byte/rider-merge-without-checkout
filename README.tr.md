# Merge Without Checkout

[English](README.md)

Bir git branch'ini diğerine, o branch'e geçmeden merge eden Rider plugin'i. Conflict'leri çözer ve sonucu push'lar. Projedeki hiçbir dosya değişmez, bu yüzden Unity import ya da compile yapmaz.

## Kullanım

1. Merge'i **alacak** branch'e sağ tıkla (branch popup'ında ya da Git log'un yanındaki ağaçta): **Merge Another Branch into This (No Checkout)...**
2. Hangi branch'ten merge edileceğini seç. Açık olan branch en üsttedir.
3. Plugin iki branch'i fetch eder ve sunucudaki hallerini merge eder. Conflict'ler listelenir; **Resolve...** Rider'ın üç panelli merge penceresini açar.
4. Mesajı kontrol et, sonra **Commit and Push**.

**Pull request içinde:** Rider'ın Pull Requests penceresinde "Branch has conflicts that must be resolved" yazıyorsa, Rider'ın kendi Resolve'unun yanındaki **Without checkout**'a tıkla. Base branch, PR'ın branch'ine merge edilir ve push'tan sonra ekran yenilenir. Aynısı başlığın sağ tık menüsünde de var: **Resolve Conflicts Without Checkout...**

**Sadece conflict'lere bakmak için:** conflict olan dosyalar PR'ın değişiklik listesinde kırmızıdır ve yanlarında "conflict" yazar. Dosyaya sağ tıklayıp **Show Conflict** de: PR'daki hali, ortak ata ve base branch'teki hali yan yana, salt okunur açılır. Without checkout'un yanındaki **Show conflicts** hepsini listeler, değişiklik listesinde olmayanları da. İşaretler, Rider PR'ı her yenilediğinde güncellenir.

Her pencerede yön yazar, örneğin `feature ← main`: soldaki alır.

## Bilmekte fayda var

- Conflict'lere bakmak sunucudan yalnızca eksik nesneleri çeker: hiçbir branch, dosya ya da index değişmez.
- Push'a kadar hiçbir branch değişmez. İptal edersen geriye yalnızca git'in kendi temizlediği sahipsiz nesneler kalır. Asla force push yapılmaz.
- Bu arada başkası push'larsa merge onun üstüne yeniden yapılır. Değişmeyen dosyalardaki çözümler korunur.
- Hedefin kendi commit'i yoksa merge commit'i oluşmaz, branch sadece ileri alınır (fast-forward).
- Hedefin yerel branch'i de ileri alınır. Burada ya da başka bir worktree'de açık olan branch için menü pasiftir. Hedefteki push'lanmamış commit'ler merge'i durdurur; kaynaktakiler için sadece uyarı çıkar.
- **Sonuç derlenmez.** Küçük conflict'ler için kullan.
- Scene, prefab ve asset dosyaları metin olarak, uyarıyla merge edilir. Sonrasında Unity'de aç.
- Dosyanın satır sonları ve BOM'u korunur. `commit.gpgsign` açıksa commit imzalanır. Commit hook'ları çalışmaz, push hook'ları çalışır.
- Çözülmeyen, bunun yerine mesajda adı yazılan conflict'ler: binary dosyalar, Git LFS dosyaları, iki tarafta farklı şekilde silinen, adı değişen ya da eklenen dosyalar, submodule'ler, UTF-8 olmayan ya da satır sonları karışık metinler. Böyle tek bir conflict bütün merge'i durdurur.

- Fork'tan gelen PR, o fork projede remote olarak ekliyse çalışır; değilse plugin bunu söyleyip durur.
- Rider'da PR içindeki bağlantılar ve kırmızı işaretler için resmi bir yer yok, satır adından bulunuyorlar. Bir Rider güncellemesinden sonra plugin güncellenene kadar kaybolabilirler. Branch menüsü bundan etkilenmez.

Rider 2026.3 (build 263) ve Git 2.38 veya üstü gerekir. Git, WSL'de değil Windows'ta kurulu olmalı.

## Kurulum

Settings > Plugins > dişli > Manage Plugin Repositories, şu adresi ekle:
`https://github.com/sertacdincel-byte/rider-merge-without-checkout/releases/latest/download/updatePlugins.xml`
Sonra Marketplace sekmesinden *Merge Without Checkout*'u kur. Güncellemeler kendiliğinden gelir.

Ya da [son sürümden](https://github.com/sertacdincel-byte/rider-merge-without-checkout/releases/latest) zip'i indir ve Install Plugin from Disk ile kur.
