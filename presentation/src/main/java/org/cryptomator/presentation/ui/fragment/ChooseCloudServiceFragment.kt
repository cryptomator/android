package org.cryptomator.presentation.ui.fragment

import android.graphics.Rect
import android.view.View
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.cryptomator.generator.Fragment
import org.cryptomator.presentation.databinding.FragmentChooseCloudServiceBinding
import org.cryptomator.presentation.model.CloudTypeModel
import org.cryptomator.presentation.presenter.ChooseCloudServicePresenter
import org.cryptomator.presentation.ui.adapter.CloudsAdapter
import org.cryptomator.presentation.ui.adapter.CloudsAdapter.OnItemClickListener
import javax.inject.Inject

@Fragment
class ChooseCloudServiceFragment : BaseFragment<FragmentChooseCloudServiceBinding>(FragmentChooseCloudServiceBinding::inflate) {

	@Inject
	lateinit var chooseCloudServicePresenter: ChooseCloudServicePresenter

	@Inject
	lateinit var cloudsAdapter: CloudsAdapter

	private val onItemClickListener = object : OnItemClickListener {
		override fun onCloudClicked(cloudTypeModel: CloudTypeModel) {
			chooseCloudServicePresenter.cloudPicked(cloudTypeModel)
		}
	}

	private var spaceForSnackbar = 0

	private val spaceForSnackbarDecoration = object : RecyclerView.ItemDecoration() {
		override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
			if (parent.getChildAdapterPosition(view) == state.itemCount - 1) {
				outRect.bottom = spaceForSnackbar
			}
		}
	}

	override fun setupView() {
		setupRecyclerView()
		chooseCloudServicePresenter.showCloudMissingSnackbarHintInLiteVariant()
	}

	fun render(cloudModels: List<CloudTypeModel>?) {
		cloudsAdapter.clear()
		cloudsAdapter.addAll(cloudModels)
	}

	private fun setupRecyclerView() {
		cloudsAdapter.setCallback(onItemClickListener)
		binding.rvChooseCloudService.recyclerView.layoutManager = LinearLayoutManager(context())
		binding.rvChooseCloudService.recyclerView.adapter = cloudsAdapter
		// smoother scrolling
		binding.rvChooseCloudService.recyclerView.setHasFixedSize(true)
		binding.rvChooseCloudService.recyclerView.addItemDecoration(spaceForSnackbarDecoration)
	}

	/** Lets the last entry scroll clear of [snackbar] while it is shown, `null` releases that space again. */
	fun reserveSpaceFor(snackbar: View?) {
		val recyclerView = binding.rvChooseCloudService.recyclerView
		spaceForSnackbar = snackbar?.let { topOnScreen(recyclerView) + recyclerView.height - topOnScreen(it) }?.coerceAtLeast(0) ?: 0
		recyclerView.invalidateItemDecorations()
	}

	private fun topOnScreen(view: View): Int = IntArray(2).also { view.getLocationOnScreen(it) }[1]
}
