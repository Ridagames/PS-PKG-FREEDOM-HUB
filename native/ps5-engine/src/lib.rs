use jni::objects::{JObject, JString, JValue};
use jni::sys::{jlong, jstring};
use jni::JNIEnv;
use ps5_dump_forge_core::{ConvertRequest, Event, Jobs};
use serde_json::json;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::path::Path;
use std::sync::{mpsc, Mutex, OnceLock};

static ACTIVE_JOB: OnceLock<Mutex<Option<(Jobs, u64)>>> = OnceLock::new();

fn inspect_file(source: String) -> Result<String, String> {
    let inspection = ps5_dump_forge_core::inspect(Path::new(&source))
        .map_err(|error| format!("Inspection impossible : {error}"))?;
    serde_json::to_string(&inspection).map_err(|error| format!("Lecture des métadonnées impossible : {error}"))
}

fn notify_progress(
    env: &mut JNIEnv,
    callback: &JObject,
    stage: String,
    done: u64,
    total: u64,
) -> Result<(), String> {
    let stage_string = env.new_string(stage).map_err(|error| error.to_string())?;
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
    let _ = env.delete_local_ref(stage_object);
    result.map(|_| ()).map_err(|error| error.to_string())
}

fn convert_file(
    source: String,
    output: String,
    target: String,
    inner: String,
    patch_base: String,
    env: &mut JNIEnv,
    callback: &JObject,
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
    let request: ConvertRequest = serde_json::from_value(request_json)
        .map_err(|error| format!("Requête de conversion invalide : {error}"))?;
    let (sender, receiver) = mpsc::channel();
    let jobs = Jobs::new(move |event| { let _ = sender.send(event); });
    let job_id = jobs.start(request);
    let active = ACTIVE_JOB.get_or_init(|| Mutex::new(None));
    if let Ok(mut slot) = active.lock() { *slot = Some((jobs, job_id)); }

    loop {
        match receiver.recv() {
            Ok(Event::Progress { job, stage, stage_done, stage_total, .. }) if job == job_id => {
                // Android affiche la progression de l'étape courante, pas le cumul de tous les passages du job.
                notify_progress(env, callback, stage, stage_done, stage_total)
                    .map_err(|error| format!("Mise à jour de progression impossible : {error}"))?;
            }
            Ok(Event::Stages { job, stages }) if job == job_id => {
                let stage = stages.first().cloned().unwrap_or_else(|| "Initialisation".to_string());
                notify_progress(env, callback, stage, 0, 0)?;
            }
            // Les journaux détaillés sont ignorés dans l'interface Android :
            // seuls les noms d'étapes normalisés alimentent le statut traduit.
            Ok(Event::Done { job, result }) if job == job_id => {
                if let Ok(mut slot) = active.lock() { *slot = None; }
                return result.map(|report| serde_json::to_string(&report)
                    .unwrap_or_else(|_| "Conversion terminée.".to_string()));
            }
            Ok(_) => {}
            Err(error) => return Err(format!("Le moteur de conversion s'est arrêté : {error}")),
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
pub extern "system" fn Java_com_venice_pkgmerger_NativeEngine_convert(
    mut env: JNIEnv, _object: JObject, source: JString, output: JString,
    target: JString, inner: JString, patch_base: JString, callback: JObject,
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
        convert_file(source, output, target, inner, patch_base, &mut env, &callback)
    }));
    let message = match result {
        Ok(Ok(report)) => format!("OK: {report}"),
        Ok(Err(error)) => format!("ERROR: {error}"),
        Err(_) => "ERROR: Le moteur natif s'est arrêté de façon inattendue.".to_string(),
    };
    into_java_string(&mut env, message)
}
