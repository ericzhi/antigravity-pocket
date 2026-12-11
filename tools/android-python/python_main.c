#include <Python.h>
#include <stdlib.h>

int main(int argc, char **argv) {
    PyConfig config;
    PyConfig_InitPythonConfig(&config);
    const char *home = getenv("POCKET_PYTHON_HOME");
    PyStatus status = PyStatus_Ok();
    if (home != NULL) {
        status = PyConfig_SetBytesString(&config, &config.home, home);
    }
    if (!PyStatus_Exception(status)) {
        status = PyConfig_SetBytesArgv(&config, argc, argv);
    }
    if (!PyStatus_Exception(status)) {
        status = Py_InitializeFromConfig(&config);
    }
    PyConfig_Clear(&config);
    if (PyStatus_Exception(status)) {
        Py_ExitStatusException(status);
    }
    // CPython's Android defaults use logcat. The workbench owns real pipes.
    if (PyRun_SimpleString(
            "import os as _os, sys as _sys\n"
            "for _name, _fd in (('stdout', 1), ('stderr', 2)):\n"
            "    _stream = _os.fdopen(_fd, 'w', buffering=1, encoding='utf-8', errors='backslashreplace', closefd=False)\n"
            "    setattr(_sys, _name, _stream)\n"
            "    setattr(_sys, '__' + _name + '__', _stream)\n"
            "del _name, _fd, _stream, _os, _sys\n") != 0) {
        Py_FinalizeEx();
        return 1;
    }
    return Py_RunMain();
}
