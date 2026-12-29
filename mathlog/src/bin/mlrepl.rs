use mathlog::{eval_repl_line, format_diagnostic, Interpreter, Value};
use std::io::{self, Write};

fn main() {
    let mut interpreter = Interpreter::new();
    let stdin = io::stdin();
    loop {
        print!("mathlog> ");
        if io::stdout().flush().is_err() {
            break;
        }
        let mut line = String::new();
        match stdin.read_line(&mut line) {
            Ok(0) => break,
            Ok(_) => {}
            Err(error) => {
                eprintln!("error: {error}");
                break;
            }
        }
        let trimmed = line.trim();
        if matches!(trimmed, "exit" | "quit") {
            break;
        }
        if trimmed.is_empty() {
            continue;
        }
        match eval_repl_line(&mut interpreter, &line) {
            Ok(value) => {
                print!("{}", interpreter.take_output());
                if value != Value::Nil {
                    println!("{value}");
                }
            }
            Err(error) => eprintln!("{}", format_diagnostic(&line, &error)),
        }
    }
}
