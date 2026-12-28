<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="src/plugin/resources/META-INF/pluginIcon_dark.svg">
  <img src="src/plugin/resources/META-INF/pluginIcon.svg" width="96" height="96" alt="Merge Without Checkout ikonu">
</picture>

# Merge Without Checkout

**Bulunduğun branch'ten çıkmadan merge et, conflict'leri çöz ve push'la.**

[![Son sürüm](https://img.shields.io/github/v/release/sertacdincel-byte/rider-merge-without-checkout?label=s%C3%BCr%C3%BCm&color=3574F0)](https://github.com/sertacdincel-byte/rider-merge-without-checkout/releases/latest) ![Rider 2026.3+](https://img.shields.io/badge/Rider-2026.3%2B-6C707E)

<a href="README.md">English</a> · <b>Türkçe</b>

[Kurulum](#kurulum) · [Kullanım](#kullanım) · [Sorun giderme](#sorun-giderme) · [Değişiklikler](CHANGELOG.md)

</div>

<div align="center">
  <img src="docs/images/conflicts.png" width="640" alt="Örnek bir depodaki merge'in conflict listesi">
  <br>
  <sub>Örnek bir depodaki merge'in conflict listesi</sub>
</div>

## Ne işe yarar

Bir Unity projesinde branch değiştirmek, asset'lerin yeniden import edilmesi ve kodun yeniden derlenmesi demektir. Bu eklenti bir Git branch'ini diğerine arka planda merge eder: projendeki hiçbir dosya değişmez, Unity'nin yapacağı bir iş de kalmaz.

## Özellikler

| Özellik | Ne sağlar |
|---|---|
| **Branch menüsünden merge** | Merge'i alacak branch'e sağ tıklaman yeter |
| **Pull request desteği** | Rider'ın kendi Resolve'unun yanındaki **Without checkout**, base branch'i PR'a merge eder |
| **Conflict'ler bir bakışta** | Conflict olan dosyalar PR'ın değişiklik listesinde kırmızıdır; **Show Conflict** iki tarafı ve ortak atayı açar |
| **Rider'ın merge penceresi** | Conflict'ler zaten bildiğin üç panelli pencerede çözülür |
| **Güvenli** | Push'a kadar hiçbir branch değişmez, asla force push yapılmaz |

## Gereksinimler

| Ne | Sürüm ya da ayrıntı |
|---|---|
| **Rider** | 2026.3 (build 263) veya üstü |
| **Git** | 2.38 veya üstü; WSL'de değil Windows'ta kurulu |

## Kurulum

### Önerilen: eklenti deposundan

Bir kez kur, güncellemeler Rider üzerinden kendiliğinden gelsin.

1. Rider'da **Settings → Plugins** ekranını aç, üstteki **⚙** simgesine tıkla ve **Manage Plugin Repositories…** seç.
2. **+** düğmesine bas, şu adresi yapıştır ve **OK** de:

   ```
   https://github.com/sertacdincel-byte/rider-merge-without-checkout/releases/latest/download/updatePlugins.xml
   ```

3. **Marketplace** sekmesinde **Merge Without Checkout** ara ve **Install**'a bas.
4. Rider'ı yeniden başlat.

**0.4.0'dan eski bir sürüm mü kurulu?** 0.4.0 yeni bir eklenti kimliği taşıdığı için Rider onu kendiliğinden güncellemez. Yukarıdaki adımları bir kez uygula, yeni sürüm eskisinin yerine geçer.

**Çalışıyor mu?** Branch popup'ında, açık olan dışında bir branch'e sağ tıkla. Menüde **Merge Another Branch into This (No Checkout)...** olmalı.

<details>
<summary><b>Zip dosyasından kurulum</b></summary>

<br>

1. [Son sürümden](https://github.com/sertacdincel-byte/rider-merge-without-checkout/releases/latest) `MergeWithoutCheckout-<sürüm>.zip` dosyasını indir. Zip'i açma.
2. **Settings → Plugins → ⚙ → Install Plugin from Disk…** seç ve zip'i göster.
3. Rider'ı yeniden başlat.

Bu yolla güncellemeler kendiliğinden gelmez.

</details>

<details>
<summary><b>Kaldırma</b></summary>

<br>

**Settings → Plugins → Installed → Merge Without Checkout → Uninstall**, ardından Rider'ı yeniden başlat.

</details>

## Kullanım

**İki branch'i merge et**

1. Merge'i **alacak** branch'e sağ tıkla (branch popup'ında ya da Git log'un yanındaki ağaçta) ve **Merge Another Branch into This (No Checkout)...** seç.
2. Hangi branch'ten merge edileceğini seç. Açık olan branch en üsttedir.
3. Conflict varsa dosyayı seç ve **Resolve...** düğmesine bas.
4. Mesajı kontrol et ve **Commit and Push**'a bas.

<div align="center"><img src="docs/images/confirm.png" width="480" alt="Push'tan önceki son adım"></div>

Her pencerede yön yazar, örneğin `feature ← main`: soldaki alır.

**Pull request'in conflict'lerini çöz**

Pull Requests penceresinde "Branch has conflicts that must be resolved" yazıyorsa **Without checkout**'a tıkla. Push'tan sonra ekran yenilenir. Aynısı başlığın sağ tık menüsünde de var: **Resolve Conflicts Without Checkout...**

**Sadece conflict'lere bak**

<div align="center"><img src="docs/images/pull-request.png" width="400" alt="PR'ın değişiklik listesinde conflict olan dosyalar"></div>

Kırmızı bir dosyaya sağ tıkla ve **Show Conflict** de. Without checkout'un yanındaki **Show conflicts** hepsini listeler.

## Bilmekte fayda var

- **Sonuç derlenmez.** Küçük conflict'ler için kullan.
- **Scene, prefab ve asset dosyaları metin olarak merge edilir** ve uyarı çıkar. Sonrasında Unity'de aç.
- **Çözülmeyenler:** binary dosyalar, Git LFS dosyaları, iki tarafta farklı şekilde silinen, adı değişen ya da eklenen dosyalar, submodule'ler, UTF-8 olmayan ya da satır sonları karışık metinler. Eklenti bunların adını yazar; böyle tek bir conflict bütün merge'i durdurur.
- Bu arada başkası push'larsa merge onun üstüne yeniden yapılır. Değişmeyen dosyalardaki çözümlerin korunur.
- Hedefin kendi commit'i yoksa merge commit'i oluşmaz, branch sadece ileri alınır (fast-forward). Hedefin yerel branch'i de ileri alınır.
- Hedefteki push'lanmamış commit'ler merge'i durdurur; kaynaktakiler için sadece uyarı çıkar.
- Conflict'lere bakmak sunucudan yalnızca eksik nesneleri çeker. İptal edersen geriye git'in kendi temizlemediği bir şey kalmaz.
- Satır sonları ve BOM korunur. `commit.gpgsign` açıksa commit imzalanır. Commit hook'ları çalışmaz, push hook'ları çalışır.
- Fork'tan gelen PR, o fork projede remote olarak ekliyse çalışır.

## Sorun giderme

| Belirti | Çözüm |
|---|---|
| Menü pasif | Branch burada ya da başka bir worktree'de açık. Ona normal yoldan merge et. |
| PR'daki bağlantılar ya da kırmızı işaretler yok | Rider'da bunlar için resmi bir yer yok; bir Rider güncellemesi, eklenti güncellenene kadar onları gizleyebilir. Branch menüsü bundan etkilenmez. |
| Merge duruyor ve dosya adları yazıyor | Bunlar eklentinin çözmediği türden conflict'ler, bkz. *Bilmekte fayda var*. Onlar için branch'i checkout et. |
| *Merge Without Checkout* Marketplace sekmesinde çıkmıyor | **Manage Plugin Repositories…** altındaki adresi ve bilgisayarının github.com'a erişebildiğini kontrol et. |

Çözülmedi mi? **Help → Show Log in Explorer** ile `idea.log`'u aç, `nocheckout` ara ve [bir issue aç](https://github.com/sertacdincel-byte/rider-merge-without-checkout/issues).

## Geliştirme

Derleme, sürüm çıkarma ve kodun nasıl çalıştığı: [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md) (İngilizce). Sürümlerdeki değişiklikler: [CHANGELOG.md](CHANGELOG.md) (İngilizce).
