use jni::objects::{GlobalRef, JObject, JByteArray, JString, JValue};
use jni::sys::{jbyteArray, jint, jlong, jstring};
use jni::JNIEnv;
use ps5_dump_forge_core::{ConvertRequest, Event, Jobs};
use serde_json::json;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::path::Path;
use std::sync::{mpsc, Arc, Mutex, OnceLock};
use std::io;
use std::time::{Duration, SystemTime, UNIX_EPOCH};
use ps5_dump_forge_core::remote::{self, FlinkPath, Remote, RemoteEntry, RemoteStat};

pub mod pkg_editor;
pub mod exfat_editor;
pub mod exfat_volume;
pub mod ufs2_editor;
pub mod pfs_editor;
pub mod volume_edit;

static ACTIVE_JOB: OnceLock<Mutex<Option<(Jobs, u64)>>> = OnceLock::new();

const SAF_KEY: &str = "8f31a9d2c4e647b0a15d9c3e7f2a6b40";

struct AndroidSafRemote {
    vm: jni::JavaVM,
    adapter: GlobalRef,
}

impl AndroidSafRemote {
    fn with_env<T>(&self, f: impl FnOnce(&mut JNIEnv) -> Result<T, String>) -> io::Result<T> {
        let mut env = self.vm.attach_current_thread()
            .map_err(|e| io::Error::other(e.to_string()))?;
        match f(&mut env) {
            Ok(value) => Ok(value),
            Err(error) => {
                if env.exception_check().unwrap_or(false) {
                    let _ = env.exception_clear();
                }
                Err(io::Error::other(error))
            }
        }
    }

    fn call_string(&self, method: &str, path: &str) -> io::Result<String> {
        self.with_env(|env| {
            let value = env.new_string(path).map_err(|e| e.to_string())?;
            let object = JObject::from(value);
            let result = env.call_method(
                self.adapter.as_obj(), method,
                "(Ljava/lang/String;)Ljava/lang/String;",
                &[JValue::Object(&object)],
            ).map_err(|e| e.to_string())?.l().map_err(|e| e.to_string())?;
            let value = JString::from(result);
            env.get_string(&value).map(|s| s.into()).map_err(|e| e.to_string())
        })
    }

    fn call_void_path(&self, method: &str, path: &str) -> io::Result<()> {
        self.with_env(|env| {
            let value = env.new_string(path).map_err(|e| e.to_string())?;
            let object = JObject::from(value);
            env.call_method(
                self.adapter.as_obj(), method, "(Ljava/lang/String;)V",
                &[JValue::Object(&object)],
            ).map(|_| ()).map_err(|e| e.to_string())
        })
    }

    fn call_void_two_paths(&self, method: &str, from: &str, to: &str) -> io::Result<()> {
        self.with_env(|env| {
            let from_value = env.new_string(from).map_err(|e| e.to_string())?;
            let from_object = JObject::from(from_value);
            let to_value = env.new_string(to).map_err(|e| e.to_string())?;
            let to_object = JObject::from(to_value);
            env.call_method(
                self.adapter.as_obj(), method,
                "(Ljava/lang/String;Ljava/lang/String;)V",
                &[JValue::Object(&from_object), JValue::Object(&to_object)],
            ).map(|_| ()).map_err(|e| e.to_string())
        })
    }
}

fn remote_mtime(value: &serde_json::Value) -> Option<SystemTime> {
    value.as_u64().map(|millis| UNIX_EPOCH + Duration::from_millis(millis))
}

impl Remote for AndroidSafRemote {
    fn stat(&self, path: &FlinkPath) -> io::Result<RemoteStat> {
        let json = self.call_string("stat", &path.path)?;
        let value: serde_json::Value = serde_json::from_str(&json).map_err(io::Error::other)?;
        match value["exists"].as_bool() {
            Some(false) => return Err(io::ErrorKind::NotFound.into()),
            Some(true) => {}
            None => return Err(io::Error::other("SAF stat omitted its exists flag")),
        }
        let dir = value["dir"].as_bool()
            .ok_or_else(|| io::Error::other("SAF stat omitted or corrupted its directory flag"))?;
        let size = value["size"].as_u64()
            .ok_or_else(|| io::Error::other("SAF stat omitted or corrupted its file size"))?;
        let link = value["link"].as_bool()
            .ok_or_else(|| io::Error::other("SAF stat omitted or corrupted its link flag"))?;
        Ok(RemoteStat {
            dir,
            size,
            mtime: remote_mtime(&value["mtime"]),
            link,
        })
    }

    fn list(&self, path: &FlinkPath) -> io::Result<Vec<RemoteEntry>> {
        let json = self.call_string("list", &path.path)?;
        let values: Vec<serde_json::Value> = serde_json::from_str(&json).map_err(io::Error::other)?;
        let mut names = std::collections::HashSet::with_capacity(values.len());
        let mut entries = Vec::with_capacity(values.len());
        for (index, value) in values.into_iter().enumerate() {
            let name = value["name"].as_str()
                .filter(|name| !name.is_empty() && *name != "." && *name != ".." &&
                    !name.contains('/') && !name.contains('\\\\') && !name.contains('\\0'))
                .ok_or_else(|| io::Error::other(format!("SAF directory entry #{} has an invalid or missing name", index + 1)))?;
            if !names.insert(name.to_owned()) {
                return Err(io::Error::other(format!("SAF directory contains duplicate entry name: {name}")));
            }
            let dir = value["dir"].as_bool()
                .ok_or_else(|| io::Error::other(format!("SAF directory entry {name} has no valid type flag")))?;
            let size = value["size"].as_u64()
                .ok_or_else(|| io::Error::other(format!("SAF directory entry {name} has no valid size")))?;
            let link = value["link"].as_bool()
                .ok_or_else(|| io::Error::other(format!("SAF directory entry {name} has no valid link flag")))?;
            let special = value["special"].as_bool()
                .ok_or_else(|| io::Error::other(format!("SAF directory entry {name} has no valid special-file flag")))?;
            let bad_name = value["bad_name"].as_bool()
                .ok_or_else(|| io::Error::other(format!("SAF directory entry {name} has no valid name-validation flag")))?;
            if bad_name {
                return Err(io::Error::other(format!("SAF directory entry {name} is marked as an invalid name")));
            }
            entries.push(RemoteEntry {
                name: name.to_owned(), dir, size, mtime: remote_mtime(&value["mtime"]),
                link, special, bad_name,
            });
        }
        Ok(entries)
    }

    fn read_at(&self, path: &FlinkPath, offset: u64, len: usize) -> io::Result<Vec<u8>> {
        self.with_env(|env| {
            let path_value = env.new_string(&path.path).map_err(|e| e.to_string())?;
            let path_object = JObject::from(path_value);
            let result = env.call_method(
                self.adapter.as_obj(), "readAt", "(Ljava/lang/String;JI)[B",
                &[JValue::Object(&path_object), JValue::Long(offset as jlong), JValue::Int(len as i32)],
            ).map_err(|e| e.to_string())?.l().map_err(|e| e.to_string())?;
            env.convert_byte_array(JByteArray::from(result)).map_err(|e| e.to_string())
        })
    }

    fn mkdir(&self, path: &FlinkPath) -> io::Result<()> {
        self.call_void_path("mkdir", &path.path)
    }

    fn create(&self, path: &FlinkPath) -> io::Result<u64> {
        self.with_env(|env| {
            let value = env.new_string(&path.path).map_err(|e| e.to_string())?;
            let object = JObject::from(value);
            env.call_method(self.adapter.as_obj(), "create", "(Ljava/lang/String;)J",
                &[JValue::Object(&object)])
                .and_then(|v| v.j()).map(|v| v as u64).map_err(|e| e.to_string())
        })
    }

    fn write_at(&self, handle: u64, offset: u64, bytes: &[u8]) -> io::Result<()> {
        self.with_env(|env| {
            let array = env.byte_array_from_slice(bytes).map_err(|e| e.to_string())?;
            let object = JObject::from(array);
            env.call_method(self.adapter.as_obj(), "writeAt", "(JJ[B)V",
                &[JValue::Long(handle as jlong), JValue::Long(offset as jlong), JValue::Object(&object)])
                .map(|_| ()).map_err(|e| e.to_string())
        })
    }

    fn sync(&self, handle: u64) -> io::Result<()> {
        self.with_env(|env| env.call_method(self.adapter.as_obj(), "sync", "(J)V",
            &[JValue::Long(handle as jlong)]).map(|_| ()).map_err(|e| e.to_string()))
    }

    fn close(&self, handle: u64) -> io::Result<()> {
        self.with_env(|env| env.call_method(self.adapter.as_obj(), "close", "(J)V",
            &[JValue::Long(handle as jlong)]).map(|_| ()).map_err(|e| e.to_string()))
    }

    fn reopen(&self, handle: u64) -> io::Result<()> {
        self.with_env(|env| env.call_method(self.adapter.as_obj(), "reopen", "(J)V",
            &[JValue::Long(handle as jlong)]).map(|_| ()).map_err(|e| e.to_string()))
    }

    fn rename_no_replace(&self, from: &FlinkPath, to: &FlinkPath) -> io::Result<()> {
        self.call_void_two_paths("renameNoReplace", &from.path, &to.path)
    }

    fn rename_replace(&self, from: &FlinkPath, to: &FlinkPath) -> io::Result<()> {
        self.call_void_two_paths("renameReplace", &from.path, &to.path)
    }

    fn remove(&self, path: &FlinkPath) -> io::Result<()> {
        self.call_void_path("remove", &path.path)
    }

    fn free_space(&self, dir: &FlinkPath) -> io::Result<u64> {
        self.with_env(|env| {
            let value = env.new_string(&dir.path).map_err(|e| e.to_string())?;
            let object = JObject::from(value);
            env.call_method(self.adapter.as_obj(), "freeSpace", "(Ljava/lang/String;)J",
                &[JValue::Object(&object)])
                .and_then(|v| v.j()).map(|v| v as u64).map_err(|e| e.to_string())
        })
    }
}


fn inspect_ps3_remote(source: String, env: &mut JNIEnv, adapter: &JObject) -> Result<String, String> {
    let vm = env.get_java_vm().map_err(|e| e.to_string())?;
    let global_adapter = env.new_global_ref(adapter).map_err(|e| e.to_string())?;
    remote::set(Arc::new(AndroidSafRemote { vm, adapter: global_adapter }));
    let path = FlinkPath::parse(Path::new(&source)).map_err(|e| format!("Chemin SAF invalide : {e}"))?;
    let remote = remote::get_for(&path).map_err(|e| format!("Source SAF inaccessible : {e}"))?;
    let mut reader = remote::RemoteReader::open(remote, &path).map_err(|e| format!("PKG PS3 inaccessible : {e}"))?;
    let size = reader.len();
    let pkg = ps5upload_pkg::ps3::parse_ps3(&mut reader, size)
        .map_err(|e| format!("Analyse du PKG PS3 impossible : {e}"))?;
    let (file_rows, empty_dirs, unsupported_items, index_warning): (Vec<serde_json::Value>, Vec<String>, usize, Option<String>) =
        match ps5upload_pkg::ps3::list_ps3_items(&mut reader, size) {
            Ok(items) => {
                let mut files = Vec::new();
                let mut directories = Vec::new();
                let mut unsupported = 0usize;
                for item in &items {
                    if item.is_directory {
                        directories.push(item.path.clone());
                    } else {
                        if !item.readable { unsupported += 1; }
                        files.push(json!({
                            "path": item.path,
                            "size": item.size,
                            "offset": item.offset,
                            "kind": item.kind,
                            "readable": item.readable
                        }));
                    }
                }
                (files, directories, unsupported, None)
            }
            Err(error) => (Vec::new(), Vec::new(), 0, Some(format!("Index des fichiers PS3 indisponible : {error}"))),
        };
    let indexed_file_count = file_rows.len();
    let indexed_directory_count = empty_dirs.len();
    let mut findings = Vec::<String>::new();
    if !pkg.kind_confident {
        findings.push(format!("Classification incertaine : {}", pkg.kind_reason));
    }
    if let Some(warning) = index_warning {
        findings.push(warning);
    }
    if unsupported_items > 0 {
        findings.push(format!("{unsupported_items} entrée(s) PS3 ont un type inconnu et restent non exportables."));
    }
    let value = json!({
        "kind": "PS3 NPDRM",
        "title": pkg.title,
        "title_id": pkg.title_id,
        "content_id": pkg.content_id,
        "version": pkg.version,
        "category": pkg.category,
        "region": pkg.region,
        "retail": pkg.retail,
        "complete": pkg.complete,
        "kind_classification": format!("{:?}", pkg.kind),
        "kind_confident": pkg.kind_confident,
        "kind_reason": pkg.kind_reason,
        "file_bytes": size,
        "total_bytes": size,
        "files": file_rows,
        "empty_dirs": empty_dirs,
        "details": [
            format!("Type de package : {:?}", pkg.kind),
            format!("Catégorie PS3 : {}", if pkg.category.is_empty() { "inconnue" } else { &pkg.category }),
            if pkg.retail { "Package retail chiffré".to_string() } else { "Package debug / non-retail".to_string() },
            if pkg.complete { "Taille déclarée cohérente".to_string() } else { "Package incomplet selon la taille déclarée".to_string() },
            "Métadonnées extraites de PARAM.SFO et de l'en-tête PS3".to_string(),
            format!("Index PS3 : {} fichier(s) et {} dossier(s) détecté(s)", indexed_file_count, indexed_directory_count)
        ],
        "findings": findings
    });
    serde_json::to_string(&value).map_err(|e| format!("Sérialisation PS3 impossible : {e}"))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_venice_pkgmerger_NativeEngine_inspectPs3Remote(
    mut env: JNIEnv, _object: JObject, source: JString, adapter: JObject,
) -> jstring {
    let source: String = match env.get_string(&source) {
        Ok(value) => value.into(),
        Err(error) => return into_java_string(&mut env, format!("ERROR: {error}")),
    };
    let result = catch_unwind(AssertUnwindSafe(|| inspect_ps3_remote(source, &mut env, &adapter)));
    let message = match result {
        Ok(Ok(value)) => format!("OK: {value}"),
        Ok(Err(error)) => format!("ERROR: {error}"),
        Err(_) => "ERROR: Inspection PS3 native interrompue.".to_string(),
    };
    into_java_string(&mut env, message)
}

fn inspect_file(source: String) -> Result<String, String> {
    let inspection = ps5_dump_forge_core::inspect(Path::new(&source))
        .map_err(|error| format!("Inspection impossible : {error}"))?;
    serde_json::to_string(&inspection).map_err(|error| format!("Lecture des métadonnées impossible : {error}"))
}

fn inspect_remote(source: String, env: &mut JNIEnv, adapter: &JObject) -> Result<String, String> {
    let vm = env.get_java_vm().map_err(|e| e.to_string())?;
    let global_adapter = env.new_global_ref(adapter).map_err(|e| e.to_string())?;
    remote::set(Arc::new(AndroidSafRemote { vm, adapter: global_adapter }));
    let inspection = ps5_dump_forge_core::inspect(Path::new(&source))
        .map_err(|error| format!("Inspection impossible : {error}"))?;
    serde_json::to_string(&inspection).map_err(|error| format!("Lecture des métadonnées impossible : {error}"))
}

fn extract_cover(source: String, env: &mut JNIEnv, adapter: &JObject) -> Result<String, String> {
    let vm = env.get_java_vm().map_err(|e| e.to_string())?;
    let global_adapter = env.new_global_ref(adapter).map_err(|e| e.to_string())?;
    remote::set(Arc::new(AndroidSafRemote { vm, adapter: global_adapter }));
    let inspection = ps5_dump_forge_core::inspect(Path::new(&source))
        .map_err(|error| format!("Lecture de la jaquette impossible : {error}"))?;
    Ok(inspection.cover.unwrap_or_default())
}

fn notify_progress(
    env: &mut JNIEnv,
    callback: &JObject,
    stage: String,
    done: u64,
    total: u64,
) -> Result<(), String> {
    let stage_string = match env.new_string(stage) {
        Ok(value) => value,
        Err(error) => {
            if env.exception_check().unwrap_or(false) { let _ = env.exception_clear(); }
            return Err(error.to_string());
        }
    };
    let stage_object = JObject::from(stage_string);
    let result = env.call_method(
        callback,
        "onProgress",
        "(Ljava/lang/String;JJ)V",
        &[
            JValue::Object(&stage_object),
            JValue::Long(done as jlong),
            JValue::Long(total as jlong),
        ],
    );
    if result.is_err() && env.exception_check().unwrap_or(false) {
        let _ = env.exception_clear();
    }
    let _ = env.delete_local_ref(stage_object);
    result.map(|_| ()).map_err(|error| error.to_string())
}

fn convert_file(
    source: String,
    output: String,
    target: String,
    inner: String,
    patch_base: String,
    edits_json: String,
    edit_rebuild: bool,
    env: &mut JNIEnv,
    callback: &JObject,
    adapter: &JObject,
) -> Result<String, String> {
    // Utilise la vérification rapide échantillonnée du moteur : elle contrôle des zones réparties
    // dans le résultat et les coutures UFS2 sans relire intégralement des dizaines de Go.
    let mut request_json = json!({
        "source": source,
        "output": output,
        "format": target,
        "full_verify": false
    });
    if target == "ffpfsc" {
        request_json["inner"] = json!(inner);
    }
    if !patch_base.trim().is_empty() {
        request_json["patch_base"] = json!(patch_base);
    }
    if edit_rebuild {
        let edits: serde_json::Value = serde_json::from_str(&edits_json)
            .map_err(|error| format!("Liste des modifications invalide : {error}"))?;
        if !edits.is_array() || edits.as_array().is_some_and(|items| items.is_empty()) {
            return Err("Aucune modification à reconstruire".to_string());
        }
        request_json["edits"] = edits;
        request_json["edit_rebuild"] = json!(true);
    }
    if !output.starts_with(&format!("flink://{SAF_KEY}/")) {
        return Err("Destination SAF invalide pour le moteur Android".to_string());
    }
    let vm = env.get_java_vm().map_err(|e| e.to_string())?;
    let global_adapter = env.new_global_ref(adapter).map_err(|e| e.to_string())?;
    remote::set(Arc::new(AndroidSafRemote { vm, adapter: global_adapter }));
    let request: ConvertRequest = serde_json::from_value(request_json)
        .map_err(|error| format!("Requête de conversion invalide : {error}"))?;
    let (sender, receiver) = mpsc::channel();
    let jobs = Jobs::new(move |event| { let _ = sender.send(event); });
    let job_id = jobs.start(request);
    let active = ACTIVE_JOB.get_or_init(|| Mutex::new(None));
    if let Ok(mut slot) = active.lock() { *slot = Some((jobs, job_id)); }

    // A Java callback failure must not let the native worker continue writing while
    // Android starts deleting its partial SAF output. Cancel and drain its terminal event.
    let cancel_and_clear = || {
        if let Ok(slot) = active.lock() {
            if let Some((active_jobs, active_id)) = slot.as_ref() {
                if *active_id == job_id {
                    active_jobs.cancel(job_id);
                }
            }
        }
        loop {
            match receiver.recv() {
                Ok(Event::Done { job, .. }) if job == job_id => break,
                Ok(_) => {}
                Err(_) => break,
            }
        }
        if let Ok(mut slot) = active.lock() {
            if slot.as_ref().is_some_and(|(_, active_id)| *active_id == job_id) {
                *slot = None;
            }
        }
    };

    loop {
        match receiver.recv() {
            Ok(Event::Progress { job, stage, stage_done, stage_total, .. }) if job == job_id => {
                // Android affiche la progression de l'étape courante, pas le cumul de tous les passages du job.
                if let Err(error) = notify_progress(env, callback, stage, stage_done, stage_total) {
                    cancel_and_clear();
                    return Err(format!("Mise à jour de progression impossible : {error}"));
                }
            }
            Ok(Event::Stages { job, stages }) if job == job_id => {
                let stage = stages.first().cloned().unwrap_or_else(|| "Initialisation".to_string());
                if let Err(error) = notify_progress(env, callback, stage, 0, 0) {
                    cancel_and_clear();
                    return Err(format!("Mise à jour des étapes impossible : {error}"));
                }
            }
            // Les journaux détaillés sont ignorés dans l'interface Android :
            // seuls les noms d'étapes normalisés alimentent le statut traduit.
            Ok(Event::Done { job, result }) if job == job_id => {
                if let Ok(mut slot) = active.lock() {
                    if slot.as_ref().is_some_and(|(_, active_id)| *active_id == job_id) {
                        *slot = None;
                    }
                }
                return result.map(|report| serde_json::to_string(&report)
                    .unwrap_or_else(|_| "Conversion terminée.".to_string()));
            }
            Ok(_) => {}
            Err(error) => {
                if let Ok(mut slot) = active.lock() {
                    if slot.as_ref().is_some_and(|(_, active_id)| *active_id == job_id) {
                        *slot = None;
                    }
                }
                return Err(format!("Le moteur de conversion s'est arrêté : {error}"));
            }
        }
    }
}

fn into_java_string(env: &mut JNIEnv, value: String) -> jstring {
    match env.new_string(value) {
        Ok(value) => value.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}


#[unsafe(no_mangle)]
pub extern "system" fn Java_com_venice_pkgmerger_NativeEngine_cancel(
    _env: JNIEnv, _object: JObject,
) {
    if let Some(active) = ACTIVE_JOB.get() {
        if let Ok(slot) = active.lock() {
            if let Some((jobs, job_id)) = slot.as_ref() {
                jobs.cancel(*job_id);
            }
        }
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_venice_pkgmerger_NativeEngine_inspect(
    mut env: JNIEnv, _object: JObject, source: JString,
) -> jstring {
    let source: String = match env.get_string(&source) {
        Ok(value) => value.into(),
        Err(error) => return into_java_string(&mut env, format!("ERROR: {error}")),
    };
    let result = catch_unwind(AssertUnwindSafe(|| inspect_file(source)));
    let message = match result {
        Ok(Ok(value)) => format!("OK: {value}"),
        Ok(Err(error)) => format!("ERROR: {error}"),
        Err(_) => "ERROR: Inspection native interrompue.".to_string(),
    };
    into_java_string(&mut env, message)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_venice_pkgmerger_NativeEngine_inspectRemote(
    mut env: JNIEnv, _object: JObject, source: JString, adapter: JObject,
) -> jstring {
    let source: String = match env.get_string(&source) {
        Ok(value) => value.into(),
        Err(error) => return into_java_string(&mut env, format!("ERROR: {error}")),
    };
    let result = catch_unwind(AssertUnwindSafe(|| inspect_remote(source, &mut env, &adapter)));
    let message = match result {
        Ok(Ok(value)) => format!("OK: {value}"),
        Ok(Err(error)) => format!("ERROR: {error}"),
        Err(_) => "ERROR: Inspection native interrompue.".to_string(),
    };
    into_java_string(&mut env, message)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_venice_pkgmerger_NativeEngine_readFileRange(
    mut env: JNIEnv, _object: JObject, source: JString, adapter: JObject,
    internal_path: JString, offset: jlong, length: jint,
) -> jbyteArray {
    let source: String = match env.get_string(&source) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    let internal_path: String = match env.get_string(&internal_path) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    if offset < 0 || length < 0 || length as usize > 4 * 1024 * 1024 { return std::ptr::null_mut(); }
    let result = catch_unwind(AssertUnwindSafe(|| {
        let vm = env.get_java_vm().map_err(|e| e.to_string())?;
        let global_adapter = env.new_global_ref(&adapter).map_err(|e| e.to_string())?;
        remote::set(Arc::new(AndroidSafRemote { vm, adapter: global_adapter }));
        ps5_dump_forge_core::read_file_range(Path::new(&source), &internal_path, offset as u64, length as usize)
            .map_err(|e| format!("Lecture du fichier interne impossible : {e}"))
    }));
    match result {
        Ok(Ok(bytes)) => env.byte_array_from_slice(&bytes).map(|v| v.into_raw()).unwrap_or(std::ptr::null_mut()),
        _ => std::ptr::null_mut(),
    }
}
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_venice_pkgmerger_NativeEngine_readPs3ItemRemote(
    mut env: JNIEnv, _object: JObject, source: JString, adapter: JObject, internal_path: JString,
) -> jbyteArray {
    let source: String = match env.get_string(&source) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    let internal_path: String = match env.get_string(&internal_path) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    let result = catch_unwind(AssertUnwindSafe(|| {
        let vm = env.get_java_vm().map_err(|e| e.to_string())?;
        let global_adapter = env.new_global_ref(&adapter).map_err(|e| e.to_string())?;
        remote::set(Arc::new(AndroidSafRemote { vm, adapter: global_adapter }));
        let path = FlinkPath::parse(Path::new(&source)).map_err(|e| e.to_string())?;
        let peer = remote::get_for(&path).map_err(|e| e.to_string())?;
        let mut reader = remote::RemoteReader::open(peer, &path).map_err(|e| e.to_string())?;
        let size = reader.len();
        ps5upload_pkg::ps3::read_ps3_item(&mut reader, size, &internal_path, 8 * 1024 * 1024)
    }));
    match result {
        Ok(Ok(bytes)) => env.byte_array_from_slice(&bytes).map(|v| v.into_raw()).unwrap_or(std::ptr::null_mut()),
        _ => std::ptr::null_mut(),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_venice_pkgmerger_NativeEngine_readPs3ItemRangeRemote(
    mut env: JNIEnv, _object: JObject, source: JString, adapter: JObject,
    absolute_file_offset: jlong, file_offset: jlong, file_size: jlong, length: jint,
) -> jbyteArray {
    let source: String = match env.get_string(&source) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    if absolute_file_offset < 0 || file_offset < 0 || file_size < 0 || length <= 0 || length as usize > 4 * 1024 * 1024 {
        return std::ptr::null_mut();
    }
    if (file_offset as u64).checked_add(length as u64).map_or(true, |end| end > file_size as u64) {
        return std::ptr::null_mut();
    }
    let result = catch_unwind(AssertUnwindSafe(|| {
        let vm = env.get_java_vm().map_err(|e| e.to_string())?;
        let global_adapter = env.new_global_ref(&adapter).map_err(|e| e.to_string())?;
        remote::set(Arc::new(AndroidSafRemote { vm, adapter: global_adapter }));
        let path = FlinkPath::parse(Path::new(&source)).map_err(|e| e.to_string())?;
        let peer = remote::get_for(&path).map_err(|e| e.to_string())?;
        let mut reader = remote::RemoteReader::open(peer, &path).map_err(|e| e.to_string())?;
        let size = reader.len();
        ps5upload_pkg::ps3::read_ps3_indexed_file_range(&mut reader, size, absolute_file_offset as u64, file_size as u64, file_offset as u64, length as u64)
    }));
    match result {
        Ok(Ok(bytes)) => env.byte_array_from_slice(&bytes).map(|v| v.into_raw()).unwrap_or(std::ptr::null_mut()),
        _ => std::ptr::null_mut(),
    }
}
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_venice_pkgmerger_NativeEngine_extractCover(
    mut env: JNIEnv, _object: JObject, source: JString, adapter: JObject,
) -> jstring {
    let source: String = match env.get_string(&source) {
        Ok(value) => value.into(),
        Err(error) => return into_java_string(&mut env, format!("ERROR: {error}")),
    };
    let result = catch_unwind(AssertUnwindSafe(|| extract_cover(source, &mut env, &adapter)));
    let message = match result {
        Ok(Ok(cover)) => format!("OK:{cover}"),
        Ok(Err(error)) => format!("ERROR: {error}"),
        Err(_) => "ERROR: Extraction de jaquette interrompue.".to_string(),
    };
    into_java_string(&mut env, message)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_venice_pkgmerger_NativeEngine_convert(
    mut env: JNIEnv, _object: JObject, source: JString, output: JString,
    target: JString, inner: JString, patch_base: JString, callback: JObject, adapter: JObject,
) -> jstring {
    let source: String = match env.get_string(&source) {
        Ok(value) => value.into(), Err(error) => return into_java_string(&mut env, format!("ERROR: {error}")),
    };
    let output: String = match env.get_string(&output) {
        Ok(value) => value.into(), Err(error) => return into_java_string(&mut env, format!("ERROR: {error}")),
    };
    let target: String = match env.get_string(&target) {
        Ok(value) => value.into(), Err(error) => return into_java_string(&mut env, format!("ERROR: {error}")),
    };
    let inner: String = match env.get_string(&inner) {
        Ok(value) => value.into(), Err(error) => return into_java_string(&mut env, format!("ERROR: {error}")),
    };
    let patch_base: String = match env.get_string(&patch_base) {
        Ok(value) => value.into(), Err(error) => return into_java_string(&mut env, format!("ERROR: {error}")),
    };
    let result = catch_unwind(AssertUnwindSafe(|| {
        convert_file(source, output, target, inner, patch_base, String::new(), false, &mut env, &callback, &adapter)
    }));
    let message = match result {
        Ok(Ok(report)) => format!("OK: {report}"),
        Ok(Err(error)) => format!("ERROR: {error}"),
        Err(_) => "ERROR: Le moteur natif s'est arrêté de façon inattendue.".to_string(),
    };
    into_java_string(&mut env, message)
}


/// Rebuilds a Fake PKG into a distinct SAF destination. The source is never used as output.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_venice_pkgmerger_NativeEngine_rebuildFakePkg(
    mut env: JNIEnv, _object: JObject, source: JString, output: JString,
    edits_json: JString, callback: JObject, adapter: JObject,
) -> jstring {
    let source: String = match env.get_string(&source) {
        Ok(value) => value.into(),
        Err(error) => return into_java_string(&mut env, format!("ERROR: Source PKG illisible : {error}")),
    };
    let output: String = match env.get_string(&output) {
        Ok(value) => value.into(),
        Err(error) => return into_java_string(&mut env, format!("ERROR: Destination PKG illisible : {error}")),
    };
    let edits_json: String = match env.get_string(&edits_json) {
        Ok(value) => value.into(),
        Err(error) => return into_java_string(&mut env, format!("ERROR: Modifications illisibles : {error}")),
    };
    if source.trim().is_empty() || output.trim().is_empty() || source == output {
        return into_java_string(&mut env,
            "ERROR: La reconstruction exige une destination distincte du Fake PKG original.".to_string());
    }
    let result = catch_unwind(AssertUnwindSafe(|| {
        convert_file(
            source,
            output,
            "pkg".to_string(),
            String::new(),
            String::new(),
            edits_json,
            true,
            &mut env,
            &callback,
            &adapter,
        )
    }));
    let message = match result {
        Ok(Ok(report)) => format!("OK: {report}"),
        Ok(Err(error)) => format!("ERROR: {error}"),
        Err(_) => "ERROR: Le moteur de reconstruction Fake PKG s'est arrêté de façon inattendue.".to_string(),
    };
    into_java_string(&mut env, message)
}

/// Rebuilds a PFS image into a distinct SAF destination, applying queued edits.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_venice_pkgmerger_NativeEngine_rebuildPfs(
    mut env: JNIEnv, _object: JObject, source: JString, output: JString,
    edits_json: JString, callback: JObject, adapter: JObject,
) -> jstring {
    let source: String = match env.get_string(&source) {
        Ok(value) => value.into(),
        Err(error) => return into_java_string(&mut env, format!("ERROR: Source FFPFS illisible : {error}")),
    };
    let output: String = match env.get_string(&output) {
        Ok(value) => value.into(),
        Err(error) => return into_java_string(&mut env, format!("ERROR: Destination FFPFS illisible : {error}")),
    };
    let edits_json: String = match env.get_string(&edits_json) {
        Ok(value) => value.into(),
        Err(error) => return into_java_string(&mut env, format!("ERROR: Modifications illisibles : {error}")),
    };
    if source.trim().is_empty() || output.trim().is_empty() || source == output {
        return into_java_string(&mut env,
            "ERROR: La reconstruction exige un nouveau fichier distinct du FFPFS original.".to_string());
    }
    let result = catch_unwind(AssertUnwindSafe(|| {
        convert_file(
            source,
            output,
            "ffpfs".to_string(),
            String::new(),
            String::new(),
            edits_json,
            true,
            &mut env,
            &callback,
            &adapter,
        )
    }));
    let message = match result {
        Ok(Ok(report)) => format!("OK: {report}"),
        Ok(Err(error)) => format!("ERROR: {error}"),
        Err(_) => "ERROR: Le moteur de reconstruction FFPFS s'est arrêté de façon inattendue.".to_string(),
    };
    into_java_string(&mut env, message)
}

/// Writes an existing source range through the guarded SAF adapter.
/// The adapter verifies the expected bytes and never changes the source length.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_venice_pkgmerger_NativeEngine_writeSourceRange(
    mut env: JNIEnv,
    _object: JObject,
    adapter: JObject,
    offset: jlong,
    expected: JByteArray,
    replacement: JByteArray,
) -> jstring {
    if offset < 0 {
        return into_java_string(&mut env, "ERROR: Offset négatif.".to_string());
    }
    let expected_len = match env.get_array_length(&expected) {
        Ok(value) => value as usize,
        Err(error) => return into_java_string(&mut env, format!("ERROR: {error}")),
    };
    let replacement_len = match env.get_array_length(&replacement) {
        Ok(value) => value as usize,
        Err(error) => return into_java_string(&mut env, format!("ERROR: {error}")),
    };
    if expected_len == 0 || expected_len != replacement_len || replacement_len > 32 * 1024 * 1024 {
        return into_java_string(&mut env, "ERROR: Plage invalide (taille différente, vide ou supérieure à 32 Mio).".to_string());
    }
    let expected_object = JObject::from(expected);
    let replacement_object = JObject::from(replacement);
    let result = env.call_method(
        &adapter,
        "writeSourceRange",
        "(J[B[B)V",
        &[
            JValue::Long(offset),
            JValue::Object(&expected_object),
            JValue::Object(&replacement_object),
        ],
    );
    match result {
        Ok(_) => into_java_string(&mut env, "OK:".to_string()),
        Err(error) => {
            if env.exception_check().unwrap_or(false) {
                let _ = env.exception_clear();
            }
            into_java_string(&mut env, format!("ERROR: Écriture directe refusée : {error}"))
        }
    }
}


/// Validates a PKG table and returns a same-size in-place replacement range.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_venice_pkgmerger_NativeEngine_planPkgReplace(
    mut env: JNIEnv, _object: JObject, header: JByteArray, table: JByteArray,
    source_size: jlong, entry_id: jint, replacement_size: jlong,
) -> jstring {
    if source_size < 0 || entry_id < 0 || replacement_size < 0 {
        return into_java_string(&mut env, "ERROR: Paramètres de planification PKG invalides.".to_string());
    }
    let header_bytes = match env.convert_byte_array(header) {
        Ok(value) => value,
        Err(error) => return into_java_string(&mut env, format!("ERROR: En-tête PKG illisible : {error}")),
    };
    let table_bytes = match env.convert_byte_array(table) {
        Ok(value) => value,
        Err(error) => return into_java_string(&mut env, format!("ERROR: Table PKG illisible : {error}")),
    };
    let result = catch_unwind(AssertUnwindSafe(|| {
        let index = pkg_editor::PkgIndex::parse(&header_bytes, &table_bytes, source_size as u64)
            .map_err(|error| error.to_string())?;
        let patch = index.plan_same_size_replace(entry_id as u32, replacement_size as u64)
            .map_err(|error| error.to_string())?;
        Ok::<serde_json::Value, String>(json!({
            "offset": patch.offset,
            "length": patch.length,
            "entryId": patch.entry_id,
            "inPlace": true,
            "requiresSignatureInvalidation": true,
            "requiresDigestRebuild": true
        }))
    }));
    match result {
        Ok(Ok(value)) => into_java_string(&mut env, format!("OK:{}", value)),
        Ok(Err(error)) => into_java_string(&mut env, format!("ERROR: {error}")),
        Err(_) => into_java_string(&mut env, "ERROR: Planification PKG interrompue.".to_string()),
    }
}


/// Plans deletion of one ordinary PKG index entry without relocating payload bytes.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_venice_pkgmerger_NativeEngine_planPkgDelete(
    mut env: JNIEnv, _object: JObject, header: JByteArray, table: JByteArray,
    source_size: jlong, entry_id: jint,
) -> jstring {
    if source_size < 0 || entry_id < 0 {
        return into_java_string(&mut env, "ERROR: Paramètres de suppression PKG invalides.".to_string());
    }
    let header_bytes = match env.convert_byte_array(header) {
        Ok(value) => value,
        Err(error) => return into_java_string(&mut env, format!("ERROR: En-tête PKG illisible : {error}")),
    };
    let table_bytes = match env.convert_byte_array(table) {
        Ok(value) => value,
        Err(error) => return into_java_string(&mut env, format!("ERROR: Table PKG illisible : {error}")),
    };
    let result = catch_unwind(AssertUnwindSafe(|| {
        let index = pkg_editor::PkgIndex::parse(&header_bytes, &table_bytes, source_size as u64)
            .map_err(|error| error.to_string())?;
        let plan = index.plan_delete(entry_id as u32).map_err(|error| error.to_string())?;
        Ok::<serde_json::Value, String>(json!({
            "tableOffset": plan.table_offset,
            "tableLength": plan.table_length,
            "entryIndex": plan.entry_index,
            "entryId": plan.entry_id,
            "newEntryCount": plan.new_entry_count,
            "inPlace": true,
            "payloadBytesReclaimed": false,
            "requiresSignatureInvalidation": true,
            "requiresDigestRebuild": true
        }))
    }));
    match result {
        Ok(Ok(value)) => into_java_string(&mut env, format!("OK:{}", value)),
        Ok(Err(error)) => into_java_string(&mut env, format!("ERROR: {error}")),
        Err(_) => into_java_string(&mut env, "ERROR: Planification de suppression PKG interrompue.".to_string()),
    }
}

/// Maps a same-size exFAT file replacement to physical source ranges.
/// The caller performs the actual multi-range transaction on the selected source.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_venice_pkgmerger_NativeEngine_planExfatReplace(
    mut env: JNIEnv, _object: JObject, boot: JByteArray, entry_set: JByteArray,
    fat: JByteArray, partition_offset: jlong, source_size: jlong,
    logical_offset: jlong, replacement_length: jlong,
) -> jstring {
    if partition_offset < 0 || source_size < 0 || logical_offset < 0 || replacement_length <= 0 {
        return into_java_string(&mut env, "ERROR: Paramètres exFAT invalides.".to_string());
    }
    let boot_bytes = match env.convert_byte_array(boot) {
        Ok(v) => v, Err(e) => return into_java_string(&mut env, format!("ERROR: Boot sector exFAT illisible : {e}")),
    };
    let entry_bytes = match env.convert_byte_array(entry_set) {
        Ok(v) => v, Err(e) => return into_java_string(&mut env, format!("ERROR: Entrée exFAT illisible : {e}")),
    };
    let fat_bytes = match env.convert_byte_array(fat) {
        Ok(v) => v, Err(e) => return into_java_string(&mut env, format!("ERROR: FAT exFAT illisible : {e}")),
    };
    if fat_bytes.len() > 64 * 1024 * 1024 {
        return into_java_string(&mut env, "ERROR: FAT exFAT trop volumineuse pour cette opération.".to_string());
    }
    let result = catch_unwind(AssertUnwindSafe(|| {
        let volume = exfat_volume::ExfatVolume::parse_boot_sector(&boot_bytes, partition_offset as u64)
            .map_err(|e| e.to_string())?;
        let file = exfat_editor::ExfatFileEntry::parse(&entry_bytes).map_err(|e| e.to_string())?;
        let clusters = volume.file_clusters(file.first_cluster, file.data_length, file.no_fat_chain, &fat_bytes)
            .map_err(|e| e.to_string())?;
        let segments = volume.map_file_range(&clusters, file.data_length, logical_offset as u64, replacement_length as u64)
            .map_err(|e| e.to_string())?;
        let mut total = 0u64;
        let mapped: Vec<serde_json::Value> = segments.into_iter().map(|segment| {
            total += segment.length;
            json!({"sourceOffset":segment.source_offset,"length":segment.length,"logicalOffset":segment.logical_offset})
        }).collect();
        if total != replacement_length as u64 { return Err("La plage exFAT n'a pas été mappée intégralement".to_string()); }
        for item in &mapped {
            let offset = item["sourceOffset"].as_u64().unwrap_or(u64::MAX);
            let length = item["length"].as_u64().unwrap_or(u64::MAX);
            if offset > source_size as u64 || length > source_size as u64 - offset {
                return Err("Une plage exFAT dépasse la source sélectionnée".to_string());
            }
        }
        Ok::<serde_json::Value, String>(json!({
            "segments":mapped,
            "length":replacement_length,
            "inPlace":true,
            "sameSizeRequired":true
        }))
    }));
    match result {
        Ok(Ok(value)) => into_java_string(&mut env, format!("OK:{}", value)),
        Ok(Err(error)) => into_java_string(&mut env, format!("ERROR: {error}")),
        Err(_) => into_java_string(&mut env, "ERROR: Planification exFAT interrompue.".to_string()),
    }
}


#[unsafe(no_mangle)]
pub extern "system" fn Java_com_venice_pkgmerger_NativeEngine_parseUfs2Superblock(
    mut env: JNIEnv, _object: JObject, bytes: JByteArray,
    image_offset: jlong, superblock_offset: jlong,
) -> jstring {
    if image_offset < 0 || superblock_offset < 0 {
        return into_java_string(&mut env, "ERROR: Offset UFS2 invalide.".to_string());
    }
    let data = match env.convert_byte_array(bytes) {
        Ok(v) => v, Err(e) => return into_java_string(&mut env, format!("ERROR: Superbloc UFS2 illisible : {e}")),
    };
    let result = catch_unwind(AssertUnwindSafe(|| {
        let sb = ufs2_editor::Ufs2Superblock::parse(image_offset as u64, superblock_offset as u64, &data)
            .map_err(|e| e.to_string())?;
        Ok::<serde_json::Value, String>(json!({
            "format":"FFPKG_UFS2","blockSize":sb.block_size,"fragmentSize":sb.fragment_size,
            "fragmentsPerBlock":sb.fragments_per_block,"inodeSize":sb.inode_size,
            "inodesPerGroup":sb.inodes_per_group,"fragmentsPerGroup":sb.fragments_per_group,
            "filesystemFragments":sb.filesystem_fragments,"cylinderGroups":sb.cylinder_groups,
            "inspectionOnly":false,"replaceSupported":true,"addSupported":false,"deleteSupported":true,"reason":"Lecture et remplacement Android direct avec cartographie vérifiée des blocs directs et indirects ; suppression limitée aux fichiers réguliers sans récupération inode/blocs ; ajout et allocation UFS2 non pris en charge."
        }))
    }));
    match result {
        Ok(Ok(value)) => into_java_string(&mut env, format!("OK:{}", value)),
        Ok(Err(error)) => into_java_string(&mut env, format!("ERROR: {error}")),
        Err(_) => into_java_string(&mut env, "ERROR: Analyse UFS2 interrompue.".to_string()),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_venice_pkgmerger_NativeEngine_parsePfsSuperblock(
    mut env: JNIEnv, _object: JObject, bytes: JByteArray,
) -> jstring {
    let data = match env.convert_byte_array(bytes) {
        Ok(v) => v, Err(e) => return into_java_string(&mut env, format!("ERROR: En-tête PFS illisible : {e}")),
    };
    let result = catch_unwind(AssertUnwindSafe(|| {
        let sb = pfs_editor::PfsSuperblock::parse(&data).map_err(|e| e.to_string())?;
        Ok::<serde_json::Value, String>(json!({
            "format":"FFPFS_PFS","version":sb.version,"blockSize":sb.block_size,
            "blockCount":sb.block_count,"inodeCount":sb.inode_count,"imageBlockCount":sb.image_block_count,
            "inodeBlockCount":sb.inode_block_count,"superrootInode":sb.superroot_inode,
            "signed":sb.is_signed(),"encrypted":sb.is_encrypted(),"inode64":sb.has_64bit_inodes(),
            "filesystemReadOnly":sb.read_only != 0,"caseInsensitive":sb.is_case_insensitive(),
            "inspectionOnly":false,"replaceSupported":true,"addSupported":false,"deleteSupported":true,
            "reason":"Lecture et remplacement direct à taille identique sur étendue contiguë db0 + taille, conforme au format PFS D32 ; suppression Android limitée au compactage des records de fichiers réguliers et au décrément du link count. Inodes/blocs non récupérés ; ajout et formats signés/chiffrés non pris en charge."
        }))
    }));
    match result {
        Ok(Ok(value)) => into_java_string(&mut env, format!("OK:{}", value)),
        Ok(Err(error)) => into_java_string(&mut env, format!("ERROR: {error}")),
        Err(_) => into_java_string(&mut env, "ERROR: Analyse PFS interrompue.".to_string()),
    }
}


#[unsafe(no_mangle)]
pub extern "system" fn Java_com_venice_pkgmerger_NativeEngine_parsePfsDirectory(
    mut env: JNIEnv, _object: JObject, bytes: JByteArray, inode_limit: jlong,
) -> jstring {
    if inode_limit <= 0 {
        return into_java_string(&mut env, "ERROR: Limite d'inodes PFS invalide.".to_string());
    }
    let data = match env.convert_byte_array(bytes) {
        Ok(v) => v, Err(e) => return into_java_string(&mut env, format!("ERROR: Répertoire PFS illisible : {e}")),
    };
    let result = catch_unwind(AssertUnwindSafe(|| {
        let entries = pfs_editor::PfsDirent::parse_all(&data, inode_limit as u64).map_err(|e| e.to_string())?;
        let values: Vec<serde_json::Value> = entries.into_iter().map(|entry| json!({
            "inode": entry.inode, "type": entry.kind, "name": entry.name, "recordSize": entry.record_size
        })).collect();
        Ok::<serde_json::Value, String>(json!({"entries": values}))
    }));
    match result {
        Ok(Ok(value)) => into_java_string(&mut env, format!("OK:{}", value)),
        Ok(Err(error)) => into_java_string(&mut env, format!("ERROR: {error}")),
        Err(_) => into_java_string(&mut env, "ERROR: Analyse du répertoire PFS interrompue.".to_string()),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_venice_pkgmerger_NativeEngine_parseExfatDirectory(
    mut env: JNIEnv, _object: JObject, bytes: JByteArray,
) -> jstring {
    let data = match env.convert_byte_array(bytes) {
        Ok(v) => v, Err(e) => return into_java_string(&mut env, format!("ERROR: Répertoire exFAT illisible : {e}")),
    };
    let result = catch_unwind(AssertUnwindSafe(|| {
        let entries = exfat_editor::parse_directory_entries(&data).map_err(|e| e.to_string())?;
        let values: Vec<serde_json::Value> = entries.into_iter().map(|item| json!({
            "recordOffset":item.record_offset,"name":item.entry.name,
            "attributes":item.entry.attributes,"firstCluster":item.entry.first_cluster,
            "dataLength":item.entry.data_length,"validDataLength":item.entry.valid_data_length,
            "noFatChain":item.entry.no_fat_chain
        })).collect();
        Ok::<serde_json::Value,String>(json!({"entries":values}))
    }));
    match result {
        Ok(Ok(value)) => into_java_string(&mut env, format!("OK:{}", value)),
        Ok(Err(error)) => into_java_string(&mut env, format!("ERROR: {error}")),
        Err(_) => into_java_string(&mut env, "ERROR: Analyse du répertoire exFAT interrompue.".to_string()),
    }
}


#[unsafe(no_mangle)]
pub extern "system" fn Java_com_venice_pkgmerger_NativeEngine_parseExfatAllocationBitmap(
    mut env: JNIEnv, _object: JObject, directory: JByteArray, cluster_count: jint,
) -> jstring {
    if cluster_count <= 0 {
        return into_java_string(&mut env, "ERROR: Nombre de clusters exFAT invalide.".to_string());
    }
    let bytes = match env.convert_byte_array(directory) {
        Ok(v) => v, Err(e) => return into_java_string(&mut env, format!("ERROR: Répertoire exFAT illisible : {e}")),
    };
    let result = catch_unwind(AssertUnwindSafe(|| {
        let bitmap = exfat_editor::parse_active_allocation_bitmap(&bytes, cluster_count as u32)
            .map_err(|e| e.to_string())?;
        Ok::<serde_json::Value,String>(json!({"firstCluster":bitmap.first_cluster,"dataLength":bitmap.data_length}))
    }));
    match result {
        Ok(Ok(value)) => into_java_string(&mut env, format!("OK:{value}")),
        Ok(Err(error)) => into_java_string(&mut env, format!("ERROR: {error}")),
        Err(_) => into_java_string(&mut env, "ERROR: Analyse du bitmap exFAT interrompue.".to_string()),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_venice_pkgmerger_NativeEngine_ufs2InodeOffset(
    mut env: JNIEnv, _object: JObject, superblock: JByteArray,
    image_offset: jlong, superblock_offset: jlong, inode_number: jlong,
) -> jstring {
    if image_offset < 0 || superblock_offset < 0 || inode_number < 0 {
        return into_java_string(&mut env, "ERROR: Paramètres inode UFS2 invalides.".to_string());
    }
    let bytes=match env.convert_byte_array(superblock){Ok(v)=>v,Err(e)=>return into_java_string(&mut env,format!("ERROR: Superbloc UFS2 illisible : {e}"))};
    let result=catch_unwind(AssertUnwindSafe(||{
        let sb=ufs2_editor::Ufs2Superblock::parse(image_offset as u64,superblock_offset as u64,&bytes).map_err(|e|e.to_string())?;
        sb.inode_offset(inode_number as u64).map_err(|e|e.to_string())
    }));
    match result{Ok(Ok(offset))=>into_java_string(&mut env,format!("OK:{offset}")),Ok(Err(e))=>into_java_string(&mut env,format!("ERROR: {e}")),Err(_)=>into_java_string(&mut env,"ERROR: Calcul d'inode UFS2 interrompu.".to_string())}
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_venice_pkgmerger_NativeEngine_planUfs2Replace(
    mut env: JNIEnv, _object: JObject, superblock: JByteArray, inode_bytes: JByteArray,
    image_offset: jlong, superblock_offset: jlong, source_size: jlong, replacement_length: jlong,
) -> jstring {
    if image_offset<0||superblock_offset<0||source_size<0||replacement_length<=0{
        return into_java_string(&mut env,"ERROR: Paramètres de remplacement UFS2 invalides.".to_string());
    }
    let sb_bytes=match env.convert_byte_array(superblock){Ok(v)=>v,Err(e)=>return into_java_string(&mut env,format!("ERROR: Superbloc UFS2 illisible : {e}"))};
    let inode_data=match env.convert_byte_array(inode_bytes){Ok(v)=>v,Err(e)=>return into_java_string(&mut env,format!("ERROR: Inode UFS2 illisible : {e}"))};
    let result=catch_unwind(AssertUnwindSafe(||{
        let sb=ufs2_editor::Ufs2Superblock::parse(image_offset as u64,superblock_offset as u64,&sb_bytes).map_err(|e|e.to_string())?;
        let inode=ufs2_editor::Ufs2Inode::parse(&inode_data).map_err(|e|e.to_string())?;
        if inode.size!=replacement_length as u64{return Err("Le remplacement UFS2 doit conserver exactement la taille du fichier".to_string())}
        let segments=sb.map_direct_file_range(&inode,0,replacement_length as u64).map_err(|e|e.to_string())?;
        let mut total=0u64;
        let values:Vec<serde_json::Value>=segments.into_iter().map(|s|{
            total+=s.length;json!({"sourceOffset":s.source_offset,"length":s.length,"logicalOffset":s.logical_offset})
        }).collect();
        if total!=replacement_length as u64{return Err("Plage UFS2 non mappée intégralement".to_string())}
        for v in &values{let o=v["sourceOffset"].as_u64().unwrap_or(u64::MAX);let n=v["length"].as_u64().unwrap_or(u64::MAX);if o>source_size as u64||n>source_size as u64-o{return Err("Une plage UFS2 dépasse la source".to_string())}}
        Ok::<serde_json::Value,String>(json!({"segments":values,"length":replacement_length,"inPlace":true,"sameSizeRequired":true}))
    }));
    match result{Ok(Ok(v))=>into_java_string(&mut env,format!("OK:{}",v)),Ok(Err(e))=>into_java_string(&mut env,format!("ERROR: {e}")),Err(_)=>into_java_string(&mut env,"ERROR: Planification UFS2 interrompue.".to_string())}
}


#[unsafe(no_mangle)]
pub extern "system" fn Java_com_venice_pkgmerger_NativeEngine_planUfs2InodeRange(
    mut env: JNIEnv, _object: JObject, superblock: JByteArray, inode_bytes: JByteArray,
    image_offset: jlong, superblock_offset: jlong, source_size: jlong,
    logical_offset: jlong, length: jlong,
) -> jstring {
    if image_offset<0||superblock_offset<0||source_size<0||logical_offset<0||length<=0 {
        return into_java_string(&mut env,"ERROR: Paramètres de lecture UFS2 invalides.".to_string());
    }
    let sb_bytes=match env.convert_byte_array(superblock){Ok(v)=>v,Err(e)=>return into_java_string(&mut env,format!("ERROR: Superbloc UFS2 illisible : {e}"))};
    let inode_data=match env.convert_byte_array(inode_bytes){Ok(v)=>v,Err(e)=>return into_java_string(&mut env,format!("ERROR: Inode UFS2 illisible : {e}"))};
    let result=catch_unwind(AssertUnwindSafe(||{
        let sb=ufs2_editor::Ufs2Superblock::parse(image_offset as u64,superblock_offset as u64,&sb_bytes).map_err(|e|e.to_string())?;
        let inode=ufs2_editor::Ufs2Inode::parse(&inode_data).map_err(|e|e.to_string())?;
        let segments=sb.map_direct_data_range(&inode,logical_offset as u64,length as u64).map_err(|e|e.to_string())?;
        let mut total=0u64;
        let values:Vec<serde_json::Value>=segments.into_iter().map(|s|{total+=s.length;json!({"sourceOffset":s.source_offset,"length":s.length,"logicalOffset":s.logical_offset})}).collect();
        if total!=length as u64{return Err("Plage UFS2 non mappée intégralement".to_string())}
        for v in &values{let o=v["sourceOffset"].as_u64().unwrap_or(u64::MAX);let n=v["length"].as_u64().unwrap_or(u64::MAX);if o>source_size as u64||n>source_size as u64-o{return Err("Une plage UFS2 dépasse la source".to_string())}}
        Ok::<serde_json::Value,String>(json!({"segments":values,"length":length}))
    }));
    match result{Ok(Ok(v))=>into_java_string(&mut env,format!("OK:{}",v)),Ok(Err(e))=>into_java_string(&mut env,format!("ERROR: {e}")),Err(_)=>into_java_string(&mut env,"ERROR: Lecture UFS2 interrompue.".to_string())}
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_venice_pkgmerger_NativeEngine_parseUfs2Directory(
    mut env: JNIEnv, _object: JObject, bytes: JByteArray, inode_limit: jlong,
) -> jstring {
    if inode_limit<=0{return into_java_string(&mut env,"ERROR: Limite d'inodes UFS2 invalide.".to_string())}
    let data=match env.convert_byte_array(bytes){Ok(v)=>v,Err(e)=>return into_java_string(&mut env,format!("ERROR: Répertoire UFS2 illisible : {e}"))};
    let result=catch_unwind(AssertUnwindSafe(||{
        let entries=ufs2_editor::Ufs2Dirent::parse_all(&data,inode_limit as u64).map_err(|e|e.to_string())?;
        let values:Vec<serde_json::Value>=entries.into_iter().map(|e|json!({"inode":e.inode,"type":e.kind,"name":e.name,"recordLength":e.record_length,"recordOffset":e.record_offset})).collect();
        Ok::<serde_json::Value,String>(json!({"entries":values}))
    }));
    match result{Ok(Ok(v))=>into_java_string(&mut env,format!("OK:{}",v)),Ok(Err(e))=>into_java_string(&mut env,format!("ERROR: {e}")),Err(_)=>into_java_string(&mut env,"ERROR: Analyse du répertoire UFS2 interrompue.".to_string())}
}


/// Runs Dump Forge's real UFS2/PFS edit planner against seekable SAF descriptors.
/// Descriptor ownership is transferred from Kotlin and always closed by this call.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_venice_pkgmerger_NativeEngine_editFilesystem(
    mut env: JNIEnv, _object: JObject,
    image_fd: jint, replacement_fd: jint, journal_dir: JString, journal_key: JString,
    format: JString, operation: JString, internal_path: JString, replacement_len: jlong,
) -> jstring {
    use std::fs::File;
    use std::os::fd::FromRawFd;
    if image_fd < 0 || replacement_len < 0 {
        if image_fd >= 0 { drop(unsafe { File::from_raw_fd(image_fd) }); }
        if replacement_fd >= 0 { drop(unsafe { File::from_raw_fd(replacement_fd) }); }
        return into_java_string(&mut env, "ERROR: Descripteur ou taille de remplacement invalide.".to_string());
    }
    let take = |fd: jint| { if fd >= 0 { drop(unsafe { File::from_raw_fd(fd) }); } };
    let journal_dir: String = match env.get_string(&journal_dir) {
        Ok(v) => v.into(), Err(e) => { take(image_fd); take(replacement_fd); return into_java_string(&mut env, format!("ERROR: Dossier journal invalide : {e}")); }
    };
    let journal_key: String = match env.get_string(&journal_key) {
        Ok(v) => v.into(), Err(e) => { take(image_fd); take(replacement_fd); return into_java_string(&mut env, format!("ERROR: Clé du journal invalide : {e}")); }
    };
    let format: String = match env.get_string(&format) {
        Ok(v) => v.into(), Err(e) => { take(image_fd); take(replacement_fd); return into_java_string(&mut env, format!("ERROR: Format invalide : {e}")); }
    };
    let operation: String = match env.get_string(&operation) {
        Ok(v) => v.into(), Err(e) => { take(image_fd); take(replacement_fd); return into_java_string(&mut env, format!("ERROR: Opération invalide : {e}")); }
    };
    let internal_path: String = match env.get_string(&internal_path) {
        Ok(v) => v.into(), Err(e) => { take(image_fd); take(replacement_fd); return into_java_string(&mut env, format!("ERROR: Chemin interne invalide : {e}")); }
    };
    let result = catch_unwind(AssertUnwindSafe(|| {
        volume_edit::edit_image(image_fd, replacement_fd, &journal_dir, &journal_key, &format, &operation, &internal_path, replacement_len as u64)
    }));
    let message = match result {
        Ok(Ok(value)) => format!("OK:{value}"),
        Ok(Err(error)) => format!("ERROR: {error}"),
        Err(_) => "ERROR: L'éditeur UFS2/PFS s'est arrêté de façon inattendue.".to_string(),
    };
    into_java_string(&mut env, message)
}
