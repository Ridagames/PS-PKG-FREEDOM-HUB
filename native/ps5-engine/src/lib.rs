use jni::objects::{JObject, JString};
use jni::sys::jstring;
use jni::JNIEnv;
use ps5_dump_forge_core::{ConvertRequest, Event, Jobs};
use serde_json::json;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::sync::mpsc;

fn convert_file(
    source: String,
    output: String,
    target: String,
    inner: String,
    patch_base: String,
) -> Result<String, String> {
    let mut request_json = json!({
        "source": source,
        "output": output,
        "format": target,
        "full_verify": true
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
    let jobs = Jobs::new(move |event| {
        let _ = sender.send(event);
    });
    let job_id = jobs.start(request);

    loop {
        match receiver.recv() {
            Ok(Event::Done { job, result }) if job == job_id => {
                return result
                    .map(|report| {
                        serde_json::to_string(&report)
                            .unwrap_or_else(|_| "Conversion terminée.".to_string())
                    });
            }
            Ok(_) => {}
            Err(error) => {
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
pub extern "system" fn Java_com_venice_pkgmerger_NativeEngine_convert(
    mut env: JNIEnv,
    _object: JObject,
    source: JString,
    output: JString,
    target: JString,
    inner: JString,
    patch_base: JString,
) -> jstring {
    let source: String = match env.get_string(&source) {
        Ok(value) => value.into(),
        Err(error) => return into_java_string(&mut env, format!("ERROR: {error}")),
    };
    let output: String = match env.get_string(&output) {
        Ok(value) => value.into(),
        Err(error) => return into_java_string(&mut env, format!("ERROR: {error}")),
    };
    let target: String = match env.get_string(&target) {
        Ok(value) => value.into(),
        Err(error) => return into_java_string(&mut env, format!("ERROR: {error}")),
    };
    let inner: String = match env.get_string(&inner) {
        Ok(value) => value.into(),
        Err(error) => return into_java_string(&mut env, format!("ERROR: {error}")),
    };
    let patch_base: String = match env.get_string(&patch_base) {
        Ok(value) => value.into(),
        Err(error) => return into_java_string(&mut env, format!("ERROR: {error}")),
    };

    let result = catch_unwind(AssertUnwindSafe(|| {
        convert_file(source, output, target, inner, patch_base)
    }));

    let message = match result {
        Ok(Ok(report)) => format!("OK: {report}"),
        Ok(Err(error)) => format!("ERROR: {error}"),
        Err(_) => "ERROR: Le moteur natif s'est arrêté de façon inattendue.".to_string(),
    };

    into_java_string(&mut env, message)
}
