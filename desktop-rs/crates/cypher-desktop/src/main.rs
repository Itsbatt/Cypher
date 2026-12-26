use cypher_core::storage::Storage;
use cypher_desktop::cli;
use cypher_desktop::ui;
use cypher_desktop::win32::SingleInstance;
use std::path::PathBuf;

fn main() {
    // Default to the ultra-lightweight `tiny-skia` software renderer (~35-65 MB RAM)
    // unless the user explicitly opts into `ICED_BACKEND=wgpu` for the GPU WGSL shader.
    if std::env::var_os("ICED_BACKEND").is_none() {
        std::env::set_var("ICED_BACKEND", "tiny-skia");
    }

    let args: Vec<String> = std::env::args().skip(1).collect();

    if args.iter().any(|a| a == "--self-test") {
        match cli::run_self_test() {
            Ok(()) => std::process::exit(0),
            Err(err) => {
                eprintln!("[self-test] FAILED: {err}");
                std::process::exit(1);
            }
        }
    }

    if let Some(pos) = args.iter().position(|a| a == "--screenshots") {
        let out = args
            .get(pos + 1)
            .map(PathBuf::from)
            .unwrap_or_else(|| Storage::data_dir().join("screenshots"));
        match cli::run_screenshot_tool(&out) {
            Ok(()) => {
                println!("Screenshots generated at {}", out.display());
                std::process::exit(0);
            }
            Err(err) => {
                eprintln!("Screenshot tool failed: {err}");
                std::process::exit(1);
            }
        }
    }

    let open_arg = args.iter().find(|a| !a.starts_with("--")).map(|s| s.as_str());
    let data_dir = Storage::data_dir();
    let Some(single_instance) = SingleInstance::acquire_or_notify(&data_dir, open_arg) else {
        // Primary instance was notified and will restore/open the file.
        return;
    };

    if let Err(err) = ui::run_gui(Some(single_instance)) {
        eprintln!("Cypher Desktop UI error: {err}");
        std::process::exit(1);
    }
}
