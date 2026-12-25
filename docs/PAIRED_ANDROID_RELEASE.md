# Совместный выпуск Android Full и RAK HA SE

Каждый новый стабильный выпуск Android — одна версия, один `versionCode`, один точный исходный commit. `app/src/main` содержит общие реализации транспорта, телеметрии, интерфейса и управления. Только вариантные платформенные адаптеры/манифесты лежат в `app/src/full` и `app/src/noSms`. Gradle-свойство `rakStoreEdition=true` выбирает SE (`ru.rak.ha.se`), а обычная сборка — Full (`ru.rak.ha`). SE сохраняет SMS-композер через системное приложение и пять виджетов, но исключает чтение/прямую отправку SMS и встроенное обновление APK. Не вести отдельный исходник или отдельную версию SE.

## Сборка

В существующем точном release pipeline запустить оба варианта автоматически, без отдельной разработки или дополнительной широкой матрицы. Переносить единственный SE smoke job для того же release-кандидата (пример `.github/workflows/store-consistency-verify-v5422.yml`). Все общие сценарии Full выполняются один раз; SE проверяет исключённые возможности, manifest/DEX, собственные виджеты, первый запуск и обновление. Для unsigned staging из чистого checkout:

```sh
bash tests/store/build_release_pair.sh "$RUNNER_TEMP/rak-unsigned-pair"
# Если существующий Full CI уже получил unsigned APK точно этого commit:
bash tests/store/build_release_pair.sh "$RUNNER_TEMP/rak-unsigned-pair" /path/to/exact-unsigned-full.apk
```

Скрипт читает одну версию из Gradle, строит Full при необходимости, затем `assembleNoSmsRelease` и `bundleNoSmsRelease`, проверяет полный набор и literal VCS source revision всех трёх файлов. Команды для ручной диагностики: `gradle :app:assembleRelease` и `gradle -PrakStoreEdition=true :app:assembleNoSmsRelease :app:bundleNoSmsRelease`. Перед подписанием как прежде проверить фактический manifest и APK/AAB с `tests/store/verify_artifacts.py --unsigned`. Unsigned precheck не является разрешением на публикацию.

## Обязательный выпускной gate

После точного успешного Full/SE CI и подписанных stage-проверок, но **до публикации Full**, проверить один и тот же commit/tree, версию/code, фактически подписанные Full APK + SE APK + SE AAB, одинаковую распределённую конфигурацию провайдеров, точную подпись, разрешения, package identities. Signed SE должна быть установлена рядом с новым Full и реально обновлена с предыдущей подписанной SE, без удаления данных. Сверить exact GitHub stage run IDs, статус `success` первой попытки, immutable artifact hashes и provenance; не подменять кандидат архивом другого run. В существующем release workflow на точном проверенном checkout выполнить без отдельной CI-матрицы:

```sh
python3 -B tests/store/release_pair.py --checkout /path/to/exact/source verify-signed \
  --full-apk /path/to/signed/full.apk --se-apk /path/to/signed/se.apk --se-aab /path/to/signed/se.aab \
  --provenance /path/to/se-stage/provenance.txt --signed-install /path/to/se-stage/signed-install.txt \
  --certificate-sha256 "$EXPECTED_SIGNER" --bundletool /path/to/bundletool.jar
```

Использовать существующие SDK/JDK инструменты (либо явно передать `--aapt`, `--apkanalyzer`, `--apksigner`, `--jarsigner`, `--keytool`, `--java`). Gate повторно использует существующий файловый verifier, проверяет APK/AAB exact VCS stamp и связывает signed-install receipt с фактическими хэшами Full и SE. Он не заменяет проверку успешных GitHub stage runs или настоящую установку. **Отсутствие хотя бы одного артефакта, различный исходник/версия, подпись, неподтверждённая миграция либо запрещённый функционал блокируют публикацию Full.** Не создавать дополнительные release-сборки из другого источника. Подписывать существующим согласованным ключом, не создавать другой без решения владельца.

RuStore: подготовить проверенный SE AAB/APK и описание, подача в консоль магазина остаётся ручной (без автоматической публикации). Проверки `python3 -B tests/store/test_release_pair.py` выполняются в существующем SE smoke job вместе с `test_verify_artifacts.py`; отдельная широкая CI не нужна. Тестовые фикстуры не используют настоящие автомобили или реальные команды.


С версии 26.12.25.1 стабильный номер записывается как **год.месяц.день.порядковый номер за день**: например, после 26.12.25.9 идёт 26.12.25.10. Числовой versionCode ведётся независимо от даты и строго возрастает; для обоих вариантов он один. Схема не меняет исторические версии и не вводит новый формат RC.

Для StoreIsolationProbe обе фазы передают `-e expectedVersion … -e expectedCode …`: при `-e upgrade seed` это фактическая версия заранее закреплённого предшественника SE, после обновления это версия кандидата из исходного Gradle/реестра. Получить ожидаемые значения из только что установленного проверяемого APK нельзя. В записи релиза различаются `previous_apk` (Full) и `paired_store_previous` (SE); не брать другой APK только потому, что у него соседний номер.
