package id.startapp.presentation.resource

import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.router.stack.ChildStack
import com.arkivanov.decompose.router.stack.StackNavigation
import com.arkivanov.decompose.router.stack.childStack
import com.arkivanov.decompose.router.stack.pop
import com.arkivanov.decompose.router.stack.pushNew
import com.arkivanov.decompose.value.Value
import com.arkivanov.essenty.backhandler.BackCallback
import com.arkivanov.essenty.instancekeeper.getOrCreate
import com.arkivanov.essenty.lifecycle.doOnDestroy
import id.startapp.core.viewmodel.BaseCrudFormViewModel
import id.startapp.core.viewmodel.CrudFormIntent
import id.startapp.core.viewmodel.CrudListIntent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlin.coroutines.CoroutineContext

private const val FORM_STATE_KEY = "form"
private const val CREATE_KEY_STATE_KEY = "createKey"
private const val VIEW_MODEL_KEY = "viewModel"
private val formStateSerializer = MapSerializer(String.serializer(), String.serializer())

/**
 * The list, detail and form screens of one [resource], with the navigation between them.
 *
 * @param can whether the signed-in user holds a `resource:action` permission
 * @param onClose leaves the list: its back button, and the system back button while it shows
 * @param context where the screens' work runs
 */
class ResourceComponent<E : Any, F : Any>(
    componentContext: ComponentContext,
    val resource: Resource<E, F>,
    private val can: (String) -> Boolean,
    private val onClose: () -> Unit,
    private val context: CoroutineContext = Dispatchers.Main,
) : ComponentContext by componentContext {

    @Serializable
    private sealed interface Config {
        @Serializable data object List : Config
        @Serializable data class Detail(val id: String) : Config
        @Serializable data class Form(val id: String?) : Config
    }

    sealed interface Child {
        class List<E : Any>(val viewModel: ResourceListViewModel<E>) : Child
        class Detail<E : Any>(val viewModel: ResourceDetailViewModel<E>) : Child
        class Form<E, F>(val viewModel: BaseCrudFormViewModel<E, F>) : Child
    }

    private val navigation = StackNavigation<Config>()

    val stack: Value<ChildStack<*, Child>>

    init {
        // Registered before the stack's own callback, which therefore wins while it has a screen to pop.
        backHandler.register(BackCallback { onClose() })
        stack = childStack(
            source = navigation,
            serializer = Config.serializer(),
            initialConfiguration = Config.List,
            handleBackButton = true,
            childFactory = ::child,
        )
    }

    val canCreate: Boolean get() = resource.form != null && can(resource.permissionFor("create"))
    val canEdit: Boolean get() = resource.form != null && can(resource.permissionFor("update"))
    val canDelete: Boolean get() = can(resource.permissionFor("delete"))

    fun openDetail(id: String) = navigation.pushNew(Config.Detail(id))

    fun openCreate() {
        if (canCreate) navigation.pushNew(Config.Form(null))
    }

    fun openEdit(id: String) {
        if (canEdit) navigation.pushNew(Config.Form(id))
    }

    /** One step back. A form with unsaved input asks first. A screen that is saving or deleting stays. */
    fun back() {
        when (val active = stack.value.active.instance) {
            is Child.Form<*, *> -> leave(active.viewModel)
            is Child.Detail<*> -> leave(active.viewModel)
            is Child.List<*> -> onClose()
        }
    }

    /** Leaves the form and drops its input. */
    fun discard() {
        if (stack.value.active.instance is Child.Form<*, *>) navigation.pop()
    }

    private fun leave(form: BaseCrudFormViewModel<*, *>) {
        val state = form.currentState
        when {
            state.isSaving -> Unit
            // Asks changes(), which also holds restored input whose record has not loaded again yet.
            !state.isSaved && form.changes().isNotEmpty() -> form.onIntent(CrudFormIntent.AskDiscard)
            else -> navigation.pop()
        }
    }

    private fun leave(detail: ResourceDetailViewModel<*>) {
        if (!detail.currentState.isDeleting) navigation.pop()
    }

    private fun child(config: Config, childContext: ComponentContext): Child = when (config) {
        Config.List -> Child.List(
            childContext.instanceKeeper.getOrCreate(VIEW_MODEL_KEY) {
                ResourceListViewModel(resource, context).also { it.onIntent(CrudListIntent.Load) }
            },
        )
        is Config.Detail -> detail(config.id, childContext)
        is Config.Form -> form(config.id, childContext)
    }

    private fun detail(id: String, childContext: ComponentContext): Child {
        val viewModel = childContext.instanceKeeper.getOrCreate(VIEW_MODEL_KEY) {
            ResourceDetailViewModel(resource, id, context).also { it.onIntent(CrudDetailIntent.Load) }
        }
        childContext.backHandler.register(BackCallback { leave(viewModel) })
        childContext.whileAlive(context) {
            viewModel.state.first { it.isDeleted }
            navigation.pop { reload() }
        }
        return Child.Detail(viewModel)
    }

    private fun form(id: String?, childContext: ComponentContext): Child {
        val spec = checkNotNull(resource.form) { "Resource '${resource.name}' has no form" }
        val restored = childContext.stateKeeper.consume(FORM_STATE_KEY, formStateSerializer)
        val createKey = childContext.stateKeeper.consume(CREATE_KEY_STATE_KEY, String.serializer())
        val viewModel = childContext.instanceKeeper.getOrCreate(VIEW_MODEL_KEY) {
            BaseCrudFormViewModel(resource.service, spec, id, restored.orEmpty(), createKey, context)
        }
        childContext.stateKeeper.register(FORM_STATE_KEY, formStateSerializer) { viewModel.changes() }
        childContext.stateKeeper.register(CREATE_KEY_STATE_KEY, String.serializer()) { viewModel.createKey }
        childContext.backHandler.register(BackCallback { leave(viewModel) })
        childContext.whileAlive(context) {
            viewModel.state.first { it.isSaved }
            navigation.pop { reload() }
        }
        return Child.Form(viewModel)
    }

    // Brings the screens still on the stack up to date after a record changed.
    private fun reload() {
        stack.value.items.forEach {
            when (val child = it.instance) {
                is Child.List<*> -> child.viewModel.onIntent(CrudListIntent.Refresh)
                is Child.Detail<*> -> child.viewModel.onIntent(CrudDetailIntent.Load)
                is Child.Form<*, *> -> Unit
            }
        }
    }
}

private fun ComponentContext.whileAlive(context: CoroutineContext, block: suspend () -> Unit) {
    val scope = CoroutineScope(context + Job())
    lifecycle.doOnDestroy { scope.cancel() }
    scope.launch { block() }
}
